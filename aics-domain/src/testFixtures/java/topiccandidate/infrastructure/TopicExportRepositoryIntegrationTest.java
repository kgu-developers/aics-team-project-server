package topiccandidate.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.List;
import jakarta.persistence.EntityManager;
import kgu.developers.domain.topicCandidate.infrastructure.TopicCandidateJpaEntity;
import kgu.developers.domain.topicCandidate.infrastructure.TopicCandidateRepositoryImpl;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ContextConfiguration;

@DataJpaTest(properties={"spring.datasource.url=jdbc:h2:mem:topic-export;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes=TopicExportRepositoryIntegrationTest.Config.class)
@Import(TopicCandidateRepositoryImpl.class)
class TopicExportRepositoryIntegrationTest {
    @SpringBootConfiguration
    @EntityScan(basePackageClasses=TopicCandidateJpaEntity.class)
    @EnableJpaRepositories("kgu.developers.domain.topicCandidate.infrastructure")
    static class Config { }
    @Autowired EntityManager entityManager;
    @Autowired TopicCandidateRepositoryImpl repository;

    @Test
    void batchQueryKeepsOnlyRequestedTeamsAndUndeletedCandidates() {
        var active=candidate(1L,"선택 분반 후보");
        var deleted=candidate(1L,"삭제 후보");
        deleted.delete();
        candidate(99L,"다른 팀 후보");
        entityManager.flush();
        assertThat(repository.findAllByTeamIdIn(List.of(1L))).extracting(c -> c.getId()).containsExactly(active.getId());
        assertThat(repository.findAllByTeamIdIn(List.of())).isEmpty();
    }
    private TopicCandidateJpaEntity candidate(Long teamId,String title) {
        var candidate=TopicCandidateJpaEntity.builder().teamId(teamId).proposerUserId("001").title(title).description("본문").build();
        entityManager.persist(candidate);
        return candidate;
    }
}
