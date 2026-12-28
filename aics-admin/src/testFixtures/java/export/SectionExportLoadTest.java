package export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.stream.LongStream;
import java.util.zip.ZipInputStream;

import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.admin.proposal.application.ProposalExportSheetProvider;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.auth.domain.LoginRole;
import kgu.developers.domain.project.application.query.ProposalExportData;
import kgu.developers.domain.project.application.query.ProposalExportQueryService;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.section.domain.Section;
import kgu.developers.domain.section.domain.SectionDetail;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.globalutils.jwt.TokenRevocationStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

// DB 지연만 모사하고 실제 제안서 시트와 ZIP을 생성한다. 운영 DB 부하 측정은 별도로 수행한다.
@EnabledIfEnvironmentVariable(named = "EXPORT_LOAD_TEST", matches = "true")
class SectionExportLoadTest {
    @Test
    void concurrentDownloads() throws Exception {
        var sections = mock(SectionQueryService.class);
        var users = mock(UserQueryService.class);
        var query = mock(ProposalExportQueryService.class);
        var revocations = mock(TokenRevocationStore.class);
        var transactions = new MeasuredTransactions();
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                .willReturn(List.of(new SectionDetail(Section.builder().id(1L).build(), null, null)));
        given(users.getUserByStudentNumber("professor"))
                .willReturn(User.builder().globalRole(UserGlobalRole.ADMIN).build());
        given(users.getUserRole(org.mockito.ArgumentMatchers.any(User.class))).willReturn(LoginRole.ADMIN);
        var data = LongStream.rangeClosed(1, 100).mapToObj(id -> new ProposalExportData(
                1L, id, "팀 " + id, "규칙".repeat(100), "매주 월요일", null,
                List.of(new ProposalExportData.Member("20260001", "학생", true, "개발", null)),
                List.of(), Map.of(), 0)).toList();
        given(query.getBySectionId(1L)).willAnswer(call -> {
            TimeUnit.MILLISECONDS.sleep(40);
            return data;
        });
        var facade = new SectionExportFacade(sections, List.of(new ProposalExportSheetProvider(query, mock(FileStorage.class))),
                Clock.systemUTC(), transactions, users, revocations);
        for (int i = 0; i < 8; i++) download(facade);
        System.out.println("EXPORT_LOAD clients,requests,seconds,requests_per_second,mean_ms,p95_ms,max_transactions,mean_transaction_ms");
        for (int clients : new int[]{1, 2, 4, 8}) {
            for (int round = 0; round < 2; round++) {
                transactions.reset();
                var executor = Executors.newFixedThreadPool(clients);
                var start = new CountDownLatch(1);
                var futures = new ArrayList<java.util.concurrent.Future<Long>>();
                int requests = 24;
                try {
                    for (int i = 0; i < requests; i++) {
                        futures.add(executor.submit(() -> {
                            start.await();
                            long before = System.nanoTime();
                            download(facade);
                            return System.nanoTime() - before;
                        }));
                    }
                    long before = System.nanoTime();
                    start.countDown();
                    long[] elapsed = new long[requests];
                    for (int i = 0; i < requests; i++) elapsed[i] = futures.get(i).get(60, TimeUnit.SECONDS);
                    double seconds = (System.nanoTime() - before) / 1e9;
                    Arrays.sort(elapsed);
                    System.out.printf(java.util.Locale.ROOT,
                            "EXPORT_LOAD %d,%d,%.3f,%.2f,%.2f,%.2f,%d,%.2f%n", clients, requests, seconds,
                            requests / seconds, Arrays.stream(elapsed).average().orElseThrow() / 1e6,
                            elapsed[(int) Math.ceil(requests * .95) - 1] / 1e6, transactions.max.get(),
                            transactions.nanos.sum() / 1e6 / transactions.count.sum());
                    assertThat(transactions.active.get()).isZero();
                    assertThat(transactions.max.get()).isLessThanOrEqualTo(2);
                } finally {
                    start.countDown();
                    executor.shutdownNow();
                    assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
                }
            }
        }
    }

    private void download(SectionExportFacade facade) throws Exception {
        var output = new ByteArrayOutputStream();
        facade.download(2026, SemesterType.FALL, null, null, "professor", 1234L).writeTo(output);
        int entries = 0;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(output.toByteArray()))) {
            while (zip.getNextEntry() != null) {
                zip.transferTo(java.io.OutputStream.nullOutputStream());
                entries++;
            }
        }
        assertThat(entries).isEqualTo(3);
    }

    static class MeasuredTransactions extends AbstractPlatformTransactionManager {
        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger max = new AtomicInteger();
        final LongAdder nanos = new LongAdder();
        final LongAdder count = new LongAdder();
        final ThreadLocal<Long> started = new ThreadLocal<>();
        final ThreadLocal<Object> current = new ThreadLocal<>();
        protected Object doGetTransaction() { return current.get() == null ? new Object() : current.get(); }
        protected boolean isExistingTransaction(Object transaction) { return current.get() == transaction; }
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            current.set(transaction);
            max.accumulateAndGet(active.incrementAndGet(), Math::max);
            started.set(System.nanoTime());
        }
        protected void doCommit(DefaultTransactionStatus status) { }
        protected void doRollback(DefaultTransactionStatus status) { }
        protected void doCleanupAfterCompletion(Object transaction) {
            nanos.add(System.nanoTime() - started.get());
            count.increment();
            started.remove();
            current.remove();
            active.decrementAndGet();
        }
        void reset() { max.set(0); nanos.reset(); count.reset(); }
    }
}
