package topiccandidate.application.query;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import jakarta.persistence.EntityManager;
import kgu.developers.domain.project.infrastructure.*;
import kgu.developers.domain.projectApproval.infrastructure.*;
import kgu.developers.domain.team.infrastructure.*;
import kgu.developers.domain.teamMember.infrastructure.*;
import kgu.developers.domain.topicCandidate.application.query.TopicExportQueryService;
import kgu.developers.domain.topicCandidate.domain.TopicCandidate;
import kgu.developers.domain.topicCandidate.infrastructure.*;
import kgu.developers.domain.topicVote.infrastructure.*;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.infrastructure.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

// 명시한 PostgreSQL에 임시 스키마만 생성·정리한다. 앱 데이터나 public 스키마는 변경하지 않는다.
@EnabledIfSystemProperty(named="topic.export.jdbc-url",matches="jdbc:postgresql:.*")
class TopicExportSnapshotIntegrationTest {
    @Test
    void candidateVoteRevisionAndConsentUseOneSnapshotDuringConcurrentUpdates() throws Exception {
        String url=System.getProperty("topic.export.jdbc-url");
        String user=System.getProperty("topic.export.jdbc-user","root");
        String password=System.getProperty("topic.export.jdbc-password","");
        var root=new JdbcTemplate(new DriverManagerDataSource(url,user,password));
        String schema="kd359_snapshot_"+UUID.randomUUID().toString().replace("-","");
        root.execute("create schema "+schema);
        var factory=new LocalContainerEntityManagerFactoryBean();
        try {
            String scopedUrl=url+(url.contains("?") ? "&" : "?")+"currentSchema="+schema;
            var source=new DriverManagerDataSource(scopedUrl,user,password);
            var jdbc=new JdbcTemplate(source);
            factory.setDataSource(source);
            factory.setPackagesToScan("kgu.developers.domain");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","create",
                "hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            factory.afterPropertiesSet();
            var manager=new JpaTransactionManager(factory.getObject());
            EntityManager em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
            var repositories=new JpaRepositoryFactory(em);
            seed(jdbc);
            var candidateRead=new CountDownLatch(1);
            var changed=new CountDownLatch(1);
            var candidates=new TopicCandidateRepositoryImpl(repositories.getRepository(JpaTopicCandidateRepository.class),em) {
                @Override public List<TopicCandidate> findAllByTeamIdIn(List<Long> ids) {
                    var result=super.findAllByTeamIdIn(ids);
                    candidateRead.countDown();
                    await(changed);
                    return result;
                }
            };
            var members=new TeamMemberRepositoryImpl(repositories.getRepository(JpaTeamMemberRepository.class),em);
            var users=new UserRepositoryImpl(repositories.getRepository(JpaUserRepository.class),repositories.getRepository(JpaUserArchiveRepository.class));
            var query=new TopicExportQueryService(
                new TeamRepositoryImpl(repositories.getRepository(JpaTeamRepository.class),members,em), candidates,
                new TopicVoteRepositoryImpl(repositories.getRepository(JpaTopicVoteRepository.class)),
                new ProjectRepositoryImpl(repositories.getRepository(JpaProjectRepository.class),em), members,
                new ProjectApprovalRepositoryImpl(repositories.getRepository(JpaProjectApprovalRepository.class)),
                new UserQueryService(users,null));
            var writer=CompletableFuture.runAsync(() -> {
                try {
                    await(candidateRead);
                    new TransactionTemplate(manager).executeWithoutResult(tx -> {
                        jdbc.update("update topic_candidate set description='after-body' where id=11");
                        jdbc.update("update topic_vote set candidate_id=12,version=1 where id=31");
                        jdbc.update("update project set title='after-project',proposal_revision=2 where id=21");
                        jdbc.update("insert into project_approval(id,project_id,user_id,proposal_revision,approved_at,created_at,updated_at) values(42,21,'001',2,now(),now(),now())");
                    });
                } finally { changed.countDown(); }
            });
            var snapshot=new TransactionTemplate(manager);
            snapshot.setReadOnly(true);
            snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            var row=snapshot.execute(tx -> query.getBySectionId(1L).get(0));
            writer.get(15,TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject("select description from topic_candidate where id=11",String.class)).isEqualTo("after-body");
            assertThat(row.project().title()).isEqualTo("before-project");
            assertThat(row.project().revision()).isEqualTo(1);
            assertThat(row.candidates().get(0).description()).isEqualTo("before-body");
            assertThat(row.votes().get(0).candidateId()).isEqualTo(11L);
            assertThat(row.approvals().get(0).id()).isEqualTo(41L);
        } finally {
            factory.destroy();
            root.execute("drop schema "+schema+" cascade");
        }
    }

    private static void await(CountDownLatch latch) {
        try { if(!latch.await(10,TimeUnit.SECONDS)) throw new AssertionError("Concurrent update timed out"); }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new RuntimeException(e); }
    }

    private static void seed(JdbcTemplate jdbc) {
        jdbc.execute("""
            insert into "user"(student_number,email,name,password,global_role,phone,created_at,updated_at) values
              ('professor','professor@example.invalid','교수','unused','ADMIN','01000000000',now(),now()),
              ('001','student@example.invalid','학생','unused','USER','01000000001',now(),now());
            insert into "course"(id,name,year,semester,status,created_at,updated_at) values(1,'테스트',2026,'FALL','ACTIVE',now(),now());
            insert into section(id,course_id,professor_id,code,name,class_time,capacity,created_at,updated_at) values(1,1,'professor','TEST','테스트','금',30,now(),now());
            insert into team(id,section_id,name,kickoff_rule,meeting_schedule,status,version,created_at,updated_at) values(1,1,'팀','규칙','금','FORMING',0,now(),now());
            insert into team_member(id,team_id,user_id,is_leader,project_role,version,created_at,updated_at) values(1,1,'001',true,'개발',0,now(),now());
            insert into topic_candidate(id,team_id,proposer_user_id,title,description,created_at,updated_at) values
              (11,1,'001','후보1','before-body',now(),now()),(12,1,'001','후보2','다른 후보',now(),now());
            insert into project(id,team_id,topic_candidate_id,title,description,goal,data_configuration,screen_configuration,approval_status,proposal_revision,version,created_at,updated_at)
              values(21,1,11,'before-project','설명','목표','[]'::jsonb,'[]'::jsonb,'DRAFT',1,0,now(),now());
            insert into topic_vote(id,team_id,candidate_id,voter_user_id,version,created_at,updated_at) values(31,1,11,'001',0,now(),now());
            insert into project_approval(id,project_id,user_id,proposal_revision,approved_at,created_at,updated_at) values(41,21,'001',1,now(),now(),now());
            """);
    }
}
