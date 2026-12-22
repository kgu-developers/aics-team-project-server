package section.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.course.domain.StatusType;
import kgu.developers.domain.course.infrastructure.CourseJpaEntity;
import kgu.developers.domain.section.infrastructure.SectionJpaEntity;
import kgu.developers.domain.section.infrastructure.SectionRepositoryImpl;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.infrastructure.UserJpaEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

@DataJpaTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:section-ownership;MODE=PostgreSQL;NON_KEYWORDS=YEAR;DB_CLOSE_DELAY=-1",
    "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = SectionOwnershipQueryIntegrationTest.Config.class)
@Import(SectionRepositoryImpl.class)
class SectionOwnershipQueryIntegrationTest {
    @SpringBootConfiguration
    @EntityScan(basePackageClasses = {SectionJpaEntity.class, CourseJpaEntity.class, UserJpaEntity.class})
    @EnableJpaRepositories("kgu.developers.domain.section.infrastructure")
    static class Config { }

    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;
    @Autowired SectionRepositoryImpl repository;

    @Test
    void databaseOwnershipOverridesASectionCachedWithThePreviousProfessor() {
        var before = professor("before");
        var after = professor("after");
        var course = CourseJpaEntity.builder().name("분반 권한 검증").year(2026)
            .semester(SemesterType.FALL).status(StatusType.ACTIVE).build();
        entityManager.persist(course);
        var section = SectionJpaEntity.builder().professor(before).course(course)
            .code("TEST").name("테스트/TEST").classTime("테스트").capacity(30).build();
        entityManager.persist(section);
        entityManager.flush();

        jdbc.update("update section set professor_id=? where id=?", after.getStudentNumber(), section.getId());

        assertThat(entityManager.find(SectionJpaEntity.class, section.getId()).getProfessor().getStudentNumber())
            .isEqualTo("before");
        assertThat(repository.existsActiveByIdAndProfessorId(section.getId(), "before")).isFalse();
        assertThat(repository.existsActiveByIdAndProfessorId(section.getId(), "after")).isTrue();
    }

    private UserJpaEntity professor(String id) {
        var professor = UserJpaEntity.builder().studentNumber(id).email(id+"@example.invalid")
            .name(id).password("unused").globalRole(UserGlobalRole.ADMIN).phone("01000000000").build();
        entityManager.persist(professor);
        return professor;
    }
}
