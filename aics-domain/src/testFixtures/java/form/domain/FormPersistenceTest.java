package form.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static form.domain.FormSchemaFixtures.schema;

import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import kgu.developers.common.json.JsonConverter;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.course.domain.StatusType;
import kgu.developers.domain.course.infrastructure.CourseJpaEntity;
import kgu.developers.domain.form.domain.Form;
import kgu.developers.domain.form.domain.FormRepository;
import kgu.developers.domain.form.domain.FormStatus;
import kgu.developers.domain.form.domain.FormVersion;
import kgu.developers.domain.form.domain.FormVersionRepository;
import kgu.developers.domain.form.domain.FormVersionStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@DataJpaTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:form;MODE=PostgreSQL;NON_KEYWORDS=YEAR;DB_CLOSE_DELAY=-1",
    "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class FormPersistenceTest {
  @SpringBootConfiguration
  @EntityScan(basePackageClasses = {Form.class, CourseJpaEntity.class})
  @EnableJpaRepositories(basePackageClasses = FormRepository.class)
  static class TestConfig {
  }

  @Autowired private FormRepository forms;
  @Autowired private FormVersionRepository versions;
  @Autowired private EntityManager entityManager;

  @Test
  void savesAndLoadsFormWithCourseAndTimestamps() {
    CourseJpaEntity course = persistCourse();
    Form form = forms.saveAndFlush(Form.create(course, "신청서", "신청 안내", FormStatus.DRAFT));
    entityManager.clear();

    Form loaded = forms.findById(form.getId()).orElseThrow();
    assertThat(loaded.getCourse().getId()).isEqualTo(course.getId());
    assertThat(entityManager.getEntityManagerFactory().getPersistenceUnitUtil()
        .isLoaded(loaded, "course")).isFalse();
    assertThat(loaded.getName()).isEqualTo("신청서");
    assertThat(loaded.getDescription()).isEqualTo("신청 안내");
    assertThat(loaded.getStatus()).isEqualTo(FormStatus.DRAFT);
    assertThat(loaded.getCreatedAt()).isNotNull();
    assertThat(loaded.getUpdatedAt()).isNotNull();
    assertThat(entityManager.createNativeQuery("select status from \"form\" where id = :id")
        .setParameter("id", form.getId()).getSingleResult()).isEqualTo("DRAFT");
  }

  @Test
  void updatesManagedFormAndKeepsCreationTime() {
    Form form = forms.saveAndFlush(Form.create(persistCourse(), "초안", null, FormStatus.DRAFT));
    LocalDateTime createdAt = form.getCreatedAt();
    form.updateName("최종 신청서");
    form.updateDescription("변경된 안내");
    form.updateStatus(FormStatus.ACTIVE);
    forms.flush();
    entityManager.clear();

    Form loaded = forms.findById(form.getId()).orElseThrow();
    assertThat(loaded.getName()).isEqualTo("최종 신청서");
    assertThat(loaded.getDescription()).isEqualTo("변경된 안내");
    assertThat(loaded.getStatus()).isEqualTo(FormStatus.ACTIVE);
    assertThat(loaded.getCreatedAt()).isEqualTo(createdAt);
    assertThat(loaded.getUpdatedAt()).isAfterOrEqualTo(createdAt);

    loaded.updateStatus(FormStatus.ARCHIVED);
    forms.flush();
    entityManager.clear();
    assertThat(forms.findById(form.getId()).orElseThrow().getStatus()).isEqualTo(FormStatus.ARCHIVED);
  }

  @Test
  void rejectsFormWithoutCourse() {
    assertThatThrownBy(() -> forms.saveAndFlush(Form.create(null, "신청서", null, FormStatus.DRAFT)))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  }

  @Test
  void rejectsVersionWithoutStatus() {
    Form form = persistForm();
    assertThatThrownBy(() -> versions.saveAndFlush(
        FormVersion.create(form, 1, schema(form.getId(), 1, "신청서"), null)))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  }

  @Test
  void savesAndLoadsVersionWithJsonSchemaAndPublicationTime() {
    Form form = persistForm();
    var schema = schema(form.getId(), 1, "캡스톤 프로젝트 등록");
    LocalDateTime publishedAt = LocalDateTime.of(2026, 12, 30, 14, 0);
    FormVersion version = versions.saveAndFlush(FormVersion.builder()
        .form(form)
        .version(1)
        .schema(schema)
        .status(FormVersionStatus.PUBLISHED)
        .publishedAt(publishedAt)
        .build());
    entityManager.clear();

    FormVersion loaded = versions.findById(version.getId()).orElseThrow();
    assertThat(loaded.getForm().getId()).isEqualTo(form.getId());
    assertThat(entityManager.getEntityManagerFactory().getPersistenceUnitUtil()
        .isLoaded(loaded, "form")).isFalse();
    assertThat(loaded.getVersion()).isEqualTo(1);
    assertThat(loaded.getSchema()).isEqualTo(JsonConverter.parse(schema.toString()));
    assertThat(loaded.getStatus()).isEqualTo(FormVersionStatus.PUBLISHED);
    assertThat(loaded.getLockVersion()).isZero();
    assertThat(loaded.getPublishedAt()).isEqualTo(publishedAt);
  }

  @Test
  void rejectsDuplicateVersionOnlyWithinSameForm() {
    Form firstForm = persistForm();
    Form secondForm = persistForm();
    var schema = schema(firstForm.getId(), 1, "신청서");
    versions.saveAndFlush(FormVersion.create(firstForm, 1, schema, FormVersionStatus.DRAFT));
    versions.saveAndFlush(FormVersion.create(firstForm, 2,
        schema(firstForm.getId(), 2, "신청서"), FormVersionStatus.DRAFT));
    versions.saveAndFlush(FormVersion.create(secondForm, 1,
        schema(secondForm.getId(), 1, "신청서"), FormVersionStatus.DRAFT));

    assertThatThrownBy(() -> versions.saveAndFlush(
        FormVersion.create(firstForm, 1, schema, FormVersionStatus.DRAFT)))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  }

  @Test
  void rejectsStaleSchemaUpdateUsingOptimisticLock() {
    Form form = persistForm();
    FormVersion stale = versions.saveAndFlush(FormVersion.create(
        form, 1, schema(form.getId(), 1, "초안"), FormVersionStatus.DRAFT));
    entityManager.clear();
    FormVersion current = versions.findById(stale.getId()).orElseThrow();
    current.updateSchema(schema(form.getId(), 1, "최신 수정"));
    versions.flush();
    assertThat(current.getLockVersion()).isEqualTo(1L);
    entityManager.clear();

    stale.updateSchema(schema(form.getId(), 1, "이전 버전의 수정"));
    assertThatThrownBy(() -> versions.saveAndFlush(stale))
        .isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
  }

  @Test
  void validatesSchemaOnPersistEvenWhenUsingBuilder() {
    Form form = persistForm();
    FormVersion version = FormVersion.builder()
        .form(form)
        .version(1)
        .schema(schema(form.getId(), 2, "불일치"))
        .status(FormVersionStatus.DRAFT)
        .build();

    assertThatThrownBy(() -> versions.saveAndFlush(version))
        .hasRootCauseInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void ignoresChangesToReturnedOrPassedSchema() {
    Form form = persistForm();
    var passed = schema(form.getId(), 1, "초안");
    FormVersion version = versions.saveAndFlush(FormVersion.create(
        form, 1, passed, FormVersionStatus.PUBLISHED));
    passed.put("title", "전달한 객체 수정");
    ((com.fasterxml.jackson.databind.node.ObjectNode) version.getSchema()).put("title", "반환된 객체 수정");
    versions.flush();
    entityManager.clear();

    FormVersion loaded = versions.findById(version.getId()).orElseThrow();
    assertThat(loaded.getSchema().path("title").asText()).isEqualTo("초안");
    assertThat(loaded.getLockVersion()).isZero();
  }

  private Form persistForm() {
    return forms.saveAndFlush(Form.create(persistCourse(), "신청서", null, FormStatus.DRAFT));
  }

  private CourseJpaEntity persistCourse() {
    CourseJpaEntity course = CourseJpaEntity.builder()
        .name("프로젝트")
        .year(2026)
        .semester(SemesterType.SPRING)
        .status(StatusType.ACTIVE)
        .build();
    entityManager.persist(course);
    entityManager.flush();
    return course;
  }
}
