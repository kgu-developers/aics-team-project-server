package export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.mock;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipInputStream;

import javax.imageio.ImageIO;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfReader;
import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.admin.proposal.application.ProposalExportSheetProvider;
import kgu.developers.domain.auth.domain.LoginRole;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.project.application.query.ProposalExportData;
import kgu.developers.domain.project.application.query.ProposalExportQueryService;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.section.domain.Section;
import kgu.developers.domain.section.domain.SectionDetail;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.globalutils.jwt.TokenRevocationStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

class SectionExportImageTest {
    @Test
    void imageRevalidationSharesTwoQueryPermitsWithOtherExportQueries() throws Exception {
        var fixture = new Fixture(10);
        var revalidating = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        willAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            revalidating.countDown();
            await(release);
            return fixture.image;
        }).given(fixture.query).getCurrentImage(1L, 1L);
        var executor = Executors.newFixedThreadPool(5);
        var downloads = new ArrayList<java.util.concurrent.Future<?>>();
        try {
            for (int i = 0; i < 4; i++) downloads.add(executor.submit(() -> { fixture.download(); return null; }));
            assertThat(revalidating.await(10, TimeUnit.SECONDS)).isTrue();
            var started = new CountDownLatch(1);
            var nextQuery = executor.submit(() -> {
                started.countDown();
                return fixture.facade.download(2026, SemesterType.FALL, null, null, "professor", 1234L);
            });
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> nextQuery.get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            release.countDown();
            for (var download : downloads) download.get(20, TimeUnit.SECONDS);
            assertThat(nextQuery.get(10, TimeUnit.SECONDS)).isNotNull();
            assertThat(fixture.transactions.max.get()).isEqualTo(2);
            assertThat(fixture.transactions.active.get()).isZero();
        } finally {
            release.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void imageLookupJoinsRecipientTransactionAndAlsoWorksWithoutOuterTransaction() throws Exception {
        var fixture = new Fixture(10);
        assertThat(fixture.transactionalQuery.getCurrentImage(1L, 1L)).isEqualTo(fixture.image);
        assertThat(fixture.transactions.count.sum()).isEqualTo(1);
        assertThat(fixture.transactions.active.get()).isZero();

        fixture.transactions.reset();
        var recipientTransaction = new TransactionTemplate(fixture.transactions);
        recipientTransaction.setReadOnly(true);
        recipientTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        recipientTransaction.execute(status -> {
            assertThat(fixture.transactionalQuery.getCurrentImage(1L, 1L)).isEqualTo(fixture.image);
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            assertThat(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel())
                    .isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            return null;
        });
        assertThat(fixture.transactions.count.sum()).isEqualTo(1);
        assertThat(fixture.transactions.max.get()).isEqualTo(1);
        assertThat(fixture.transactions.active.get()).isZero();
    }

    @Test
    void fourImageTransfersRunOutsideQueryPermitsAndTransactions() throws Exception {
        var fixture = new Fixture(10);
        var transferring = new CountDownLatch(4);
        var release = new CountDownLatch(1);
        given(fixture.storage.download("image-key")).willAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            transferring.countDown();
            await(release);
            return new ByteArrayInputStream(fixture.png);
        });
        var executor = Executors.newFixedThreadPool(5);
        var downloads = new ArrayList<java.util.concurrent.Future<?>>();
        try {
            for (int i = 0; i < 4; i++) downloads.add(executor.submit(() -> { fixture.download(); return null; }));
            assertThat(transferring.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(fixture.transactions.active.get()).isZero();
            var nextQuery = executor.submit(() -> fixture.facade.download(
                    2026, SemesterType.FALL, null, null, "professor", 1234L));
            assertThat(nextQuery.get(10, TimeUnit.SECONDS)).isNotNull();
            release.countDown();
            for (var download : downloads) download.get(20, TimeUnit.SECONDS);
            assertThat(fixture.transactions.max.get()).isLessThanOrEqualTo(2);
        } finally {
            release.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "EXPORT_IMAGE_LOAD_TEST", matches = "true")
    void measuresHeapDuringConcurrentImageDownloads() throws Exception {
        System.out.println("EXPORT_IMAGE_LOAD java=" + System.getProperty("java.version")
                + " os=" + System.getProperty("os.name") + " arch=" + System.getProperty("os.arch"));
        System.out.println("EXPORT_IMAGE_LOAD pixels,png_bytes,clients,max_heap_mib,baseline_mib,peak_mib,delta_mib,post_gc_mib,elapsed_ms,max_transactions");
        for (int imageSide : new int[]{2048, 4000}) measureHeap(imageSide);
    }

    private void measureHeap(int imageSide) throws Exception {
        var fixture = new Fixture(imageSide);
        fixture.download();
        fixture.download();
        var memory = ManagementFactory.getMemoryMXBean();
        for (int clients : new int[]{1, 2, 4}) {
            var simultaneousReads = new CyclicBarrier(clients);
            willAnswer(call -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                simultaneousReads.await(20, TimeUnit.SECONDS);
                return new ByteArrayInputStream(fixture.png);
            }).given(fixture.storage).download("image-key");
            fixture.transactions.reset();
            System.gc();
            long baseline = memory.getHeapMemoryUsage().getUsed();
            var peak = new AtomicLong(baseline);
            var sampler = Executors.newSingleThreadScheduledExecutor();
            var executor = Executors.newFixedThreadPool(clients);
            var start = new CountDownLatch(1);
            long before = System.nanoTime();
            try {
                sampler.scheduleAtFixedRate(() -> peak.accumulateAndGet(
                        memory.getHeapMemoryUsage().getUsed(), Math::max), 0, 5, TimeUnit.MILLISECONDS);
                var downloads = new ArrayList<java.util.concurrent.Future<?>>();
                for (int i = 0; i < clients; i++) downloads.add(executor.submit(() -> {
                    start.await();
                    fixture.download();
                    return null;
                }));
                start.countDown();
                for (var download : downloads) download.get(60, TimeUnit.SECONDS);
                peak.accumulateAndGet(memory.getHeapMemoryUsage().getUsed(), Math::max);
            } finally {
                start.countDown();
                executor.shutdownNow();
                sampler.shutdownNow();
                assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
                assertThat(sampler.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
            }
            double elapsed = (System.nanoTime() - before) / 1e6;
            System.gc();
            System.out.printf(java.util.Locale.ROOT,
                    "EXPORT_IMAGE_LOAD %dx%d,%d,%d,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%d%n",
                    imageSide, imageSide, fixture.png.length, clients, memory.getHeapMemoryUsage().getMax() / 1048576.0,
                    baseline / 1048576.0, peak.get() / 1048576.0, (peak.get() - baseline) / 1048576.0,
                    memory.getHeapMemoryUsage().getUsed() / 1048576.0, elapsed, fixture.transactions.max.get());
            assertThat(fixture.transactions.active.get()).isZero();
            assertThat(fixture.transactions.max.get()).isLessThanOrEqualTo(2);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static class Fixture {
        final ProposalExportQueryService query = mock(ProposalExportQueryService.class);
        final FileStorage storage = mock(FileStorage.class);
        final SectionExportLoadTest.MeasuredTransactions transactions = new SectionExportLoadTest.MeasuredTransactions();
        final ProposalExportData.Image image = new ProposalExportData.Image("screen.png", "확인됨", "image-key");
        final byte[] png;
        final SectionExportFacade facade;
        final ProposalExportQueryService transactionalQuery;

        Fixture(int imageSide) throws Exception {
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(imageSide, imageSide, BufferedImage.TYPE_INT_ARGB), "png", bytes);
            png = bytes.toByteArray();
            var sections = mock(SectionQueryService.class);
            var users = mock(UserQueryService.class);
            given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                    .willReturn(List.of(new SectionDetail(Section.builder().id(1L).build(), null, null)));
            given(users.getUserByStudentNumber("professor")).willReturn(User.builder().build());
            given(users.getUserRole(org.mockito.ArgumentMatchers.any(User.class))).willReturn(LoginRole.ADMIN);
            var proposal = new ProposalExportData.Proposal(11L, null, "제안서", "본문", null, null,
                    new ObjectMapper().readTree("[{\"imageFileId\":1}]"), null, null, null, null, null, 0, null, null);
            given(query.getBySectionId(1L)).willReturn(List.of(new ProposalExportData(
                    1L, 1L, "팀", null, null, proposal, List.of(), List.of(), Map.of(1L, image), 1)));
            given(query.getCurrentImage(1L, 1L)).willAnswer(call -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                return image;
            });
            given(storage.download("image-key")).willAnswer(call -> new ByteArrayInputStream(png));
            var proxy = new ProxyFactory(query);
            proxy.setProxyTargetClass(true);
            var interceptor = new TransactionInterceptor();
            interceptor.setTransactionManager(transactions);
            interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
            proxy.addAdvice(interceptor);
            transactionalQuery = (ProposalExportQueryService) proxy.getProxy();
            facade = new SectionExportFacade(sections, List.of(new ProposalExportSheetProvider(transactionalQuery, storage)),
                    Clock.systemUTC(), transactions, users, mock(TokenRevocationStore.class));
        }

        void download() throws Exception {
            var output = new ByteArrayOutputStream();
            facade.download(2026, SemesterType.FALL, null, null, "professor", 1234L).writeTo(output);
            int pdfs = 0;
            int entries = 0;
            try (var zip = new ZipInputStream(new ByteArrayInputStream(output.toByteArray()))) {
                java.util.zip.ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    entries++;
                    if (entry.getName().endsWith(".pdf")) {
                        try (var reader = new PdfReader(zip.readAllBytes())) {
                            boolean foundImage = false;
                            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                                var objects = reader.getPageN(page).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.XOBJECT);
                                if (objects == null) continue;
                                for (var name : objects.getKeys()) {
                                    var object = (com.lowagie.text.pdf.PdfDictionary) PdfReader.getPdfObject(objects.get(name));
                                    if (!PdfName.IMAGE.equals(object.getAsName(PdfName.SUBTYPE))) continue;
                                    assertThat(object.getAsNumber(PdfName.WIDTH).intValue()).isLessThanOrEqualTo(1600);
                                    assertThat(object.getAsNumber(PdfName.HEIGHT).intValue()).isLessThanOrEqualTo(1600);
                                    foundImage = true;
                                }
                            }
                            assertThat(foundImage).isTrue();
                        }
                        pdfs++;
                    } else zip.transferTo(java.io.OutputStream.nullOutputStream());
                }
            }
            assertThat(entries).isEqualTo(4);
            assertThat(pdfs).isEqualTo(1);
        }
    }
}
