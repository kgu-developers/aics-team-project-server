package team.application.query;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import jakarta.persistence.EntityManager;
import kgu.developers.domain.enrollment.infrastructure.*;
import kgu.developers.domain.team.application.query.TeamExportQueryService;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.infrastructure.*;
import kgu.developers.domain.teamMember.infrastructure.*;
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

// 명시한 PostgreSQL에 테스트 전용 스키마만 생성·정리하여 기존 로컬 데이터를 보존한다.
@EnabledIfSystemProperty(named = "team.export.jdbc-url", matches = "jdbc:postgresql:.*")
class TeamExportSnapshotIntegrationTest {
    @Test
    void teamMembershipContactsAndGradeUseOneSnapshotDuringConcurrentUpdates() throws Exception {
        String url = System.getProperty("team.export.jdbc-url");
        String user = System.getProperty("team.export.jdbc-user", "root");
        String password = System.getProperty("team.export.jdbc-password", "");
        var root = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        String schema = "kd360_snapshot_" + UUID.randomUUID().toString().replace("-", "");
        root.execute("create schema " + schema);
        var factory = new LocalContainerEntityManagerFactoryBean();
        try {
            var source = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema, user, password);
            var jdbc = new JdbcTemplate(source);
            factory.setDataSource(source);
            factory.setPackagesToScan("kgu.developers.domain");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            factory.afterPropertiesSet();
            var manager = new JpaTransactionManager(factory.getObject());
            EntityManager em = SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
            var repositories = new JpaRepositoryFactory(em);
            seed(jdbc);
            var teamRead = new CountDownLatch(1);
            var changed = new CountDownLatch(1);
            var members = new TeamMemberRepositoryImpl(repositories.getRepository(JpaTeamMemberRepository.class), em);
            var teams = new TeamRepositoryImpl(repositories.getRepository(JpaTeamRepository.class), members, em) {
                @Override public List<Team> findAllBySectionId(Long id) {
                    var result = super.findAllBySectionId(id);
                    teamRead.countDown();
                    await(changed);
                    return result;
                }
            };
            var users = new UserRepositoryImpl(repositories.getRepository(JpaUserRepository.class), repositories.getRepository(JpaUserArchiveRepository.class));
            var query = new TeamExportQueryService(teams, members, new UserQueryService(users, null),
                new EnrollmentRepositoryImpl(repositories.getRepository(JpaEnrollmentRepository.class)));
            var writer = CompletableFuture.runAsync(() -> {
                try {
                    await(teamRead);
                    new TransactionTemplate(manager).executeWithoutResult(tx -> {
                        jdbc.update("update team set name='after-team' where id=1");
                        jdbc.update("update team_member set is_leader=false,project_role='after-role',version=1 where id=1");
                        jdbc.update("update \"user\" set email='after@test.invalid',phone='+821099999999' where student_number='001'");
                        jdbc.update("update enrollment set grade='4' where id=1");
                    });
                } finally { changed.countDown(); }
            });
            var snapshot = new TransactionTemplate(manager);
            snapshot.setReadOnly(true);
            snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            var data = snapshot.execute(tx -> query.getBySectionId(1L));
            writer.get(15, TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject("select grade from enrollment where id=1", String.class)).isEqualTo("4");
            assertThat(data).extracting(row -> row.teamId()).containsExactly(1L, 3L);
            assertThat(data.get(1).members()).isEmpty();
            var team = data.get(0);
            assertThat(team.teamName()).isEqualTo("before-team");
            assertThat(team.members()).hasSize(1);
            var member = team.members().get(0);
            assertThat(member.projectRole()).isEqualTo("before-role");
            assertThat(member.leader()).isTrue();
            assertThat(member.email()).isEqualTo("before@test.invalid");
            assertThat(member.phone()).isEqualTo("01012345678");
            assertThat(member.grade()).isEqualTo("3");
        } finally {
            factory.destroy();
            root.execute("drop schema " + schema + " cascade");
        }
    }

    private static void await(CountDownLatch latch) {
        try { if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("Concurrent update timed out"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new RuntimeException(e); }
    }

    private static void seed(JdbcTemplate jdbc) {
        jdbc.execute("""
            insert into "user"(student_number,email,name,password,global_role,phone,created_at,updated_at) values
              ('professor','professor@test.invalid','교수','unused','ADMIN','01000000000',now(),now()),
              ('001','before@test.invalid','학생','unused','USER','01012345678',now(),now()),
              ('002','deleted@test.invalid','삭제소속','unused','USER','01000000002',now(),now());
            insert into "course"(id,name,year,semester,status,created_at,updated_at) values(1,'테스트',2026,'FALL','ACTIVE',now(),now());
            insert into section(id,course_id,professor_id,code,name,class_time,capacity,created_at,updated_at) values(1,1,'professor','TEST','테스트','금',30,now(),now());
            insert into team(id,section_id,name,kickoff_rule,meeting_schedule,status,version,created_at,updated_at,deleted_at) values
              (1,1,'before-team','규칙','금','FORMING',0,now(),now(),null),
              (2,1,'삭제팀','규칙','금','FORMING',0,now(),now(),now()),
              (3,1,'빈팀','규칙','금','FORMING',0,now(),now(),null);
            insert into team_member(id,team_id,user_id,is_leader,project_role,version,created_at,updated_at,deleted_at) values
              (1,1,'001',true,'before-role',0,now(),now(),null),
              (2,1,'002',false,'삭제소속',0,now(),now(),now()),
              (3,2,'001',true,'삭제팀소속',0,now(),now(),null);
            insert into enrollment(id,section_id,user_id,role,status,grade,created_at,updated_at) values
              (1,1,'001','STUDENT','ACTIVE','3',now(),now()),
              (2,2,'001','STUDENT','ACTIVE','9',now(),now());
            """);
    }
}
