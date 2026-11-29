package com.example.learnweave.identity;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.learnweave.identity.dto.RegisterRequest;
import com.example.learnweave.identity.entity.IdentityUser;
import com.example.learnweave.identity.mapper.IdentitySecurityEventMapper;
import com.example.learnweave.identity.mapper.IdentityUserMapper;
import com.example.learnweave.identity.mapper.LearnerLinkMapper;
import com.example.learnweave.identity.service.impl.AccountServiceImpl;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real Flyway/MySQL coverage for account lifecycle operations; requires an isolated MySQL server root URL. */
@EnabledIfEnvironmentVariable(named = "LW_MYSQL_TEST_URL", matches = ".+")
class IdentityMysqlTest {
    private String database;
    private DriverManagerDataSource adminDataSource;
    private JdbcTemplate jdbc;
    private JdbcTransactionManager transactionManager;
    private IdentityUserMapper users;
    private AccountServiceImpl accounts;
    private BCryptPasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() throws Exception {
        String url = System.getenv("LW_MYSQL_TEST_URL");
        if (!url.matches("jdbc:mysql://[^/]+/")) {
            throw new IllegalArgumentException("Expected server-root JDBC URL");
        }
        adminDataSource = new DriverManagerDataSource(url,
                System.getenv("LW_MYSQL_TEST_USER"), System.getenv("LW_MYSQL_TEST_PASSWORD"));
        database = "lw_identity_test_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(adminDataSource).execute("CREATE DATABASE `" + database + "` CHARACTER SET utf8mb4");
        var dataSource = new DriverManagerDataSource(url + database + "?connectionTimeZone=UTC",
                System.getenv("LW_MYSQL_TEST_USER"), System.getenv("LW_MYSQL_TEST_PASSWORD"));
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .validateMigrationNaming(true).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        transactionManager = new JdbcTransactionManager(dataSource);

        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(IdentityUserMapper.class);
        configuration.addMapper(LearnerLinkMapper.class);
        configuration.addMapper(IdentitySecurityEventMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setConfiguration(configuration);
        factory.setMapperLocations(new PathMatchingResourcePatternResolver()
                .getResources("classpath*:mapper/**/*.xml"));
        var template = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject()));
        users = template.getMapper(IdentityUserMapper.class);
        var learners = template.getMapper(LearnerLinkMapper.class);
        var events = template.getMapper(IdentitySecurityEventMapper.class);
        passwordEncoder = new BCryptPasswordEncoder(4);
        accounts = new AccountServiceImpl(users, learners, events, passwordEncoder);
    }

    @AfterEach
    void tearDown() {
        if (database != null && database.matches("lw_identity_test_[a-f0-9]{32}")) {
            new JdbcTemplate(adminDataSource).execute("DROP DATABASE IF EXISTS `" + database + "`");
        }
    }

    @Test
    void administratorListUsesXmlCursorAndAllowsAccountsWithoutLearnerLinks() {
        String adminId = createAdmin("admin-a", "admin-password");
        accounts.register(new RegisterRequest("member_a", "member-password", "Member A"));
        accounts.register(new RegisterRequest("member_b", "member-password", "Member B"));

        var first = accounts.listUsers(adminId, "active", null, 1);
        var second = accounts.listUsers(adminId, "active", first.nextCursor(), 2);

        assertThat(first.items()).hasSize(1);
        assertThat(first.nextCursor()).isNotBlank();
        assertThat(second.items()).hasSize(2);
        List<String> ids = new java.util.ArrayList<>();
        first.items().forEach(row -> ids.add(row.userId()));
        second.items().forEach(row -> ids.add(row.userId()));
        assertThat(ids).hasSize(3).doesNotHaveDuplicates();
        assertThat(first.items()).allSatisfy(row -> assertThat(row.version()).isZero());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM identity_user", Long.class)).isEqualTo(3L);
    }

    @Test
    void passwordStatusRoleResetAndRevokeChangesAreAtomicAndAudited() {
        String adminId = createAdmin("admin-b", "admin-password");
        accounts.register(new RegisterRequest("member_c", "member-password", "Member C"));
        IdentityUser target = find("member_c");

        inTransaction(() -> accounts.changeStatus(adminId, target.getPublicId(), "disabled", 0,
                "admin-password", "request-status-1"));
        IdentityUser disabled = find("member_c");
        assertThat(disabled.getStatus()).isEqualTo("disabled");
        assertThat(disabled.getAuthVersion()).isEqualTo(1L);
        assertThat(disabled.getVersion()).isEqualTo(1L);

        inTransaction(() -> accounts.changeStatus(adminId, target.getPublicId(), "active", 1,
                "admin-password", "request-status-2"));
        inTransaction(() -> accounts.changeRole(adminId, target.getPublicId(), "admin", 2,
                "admin-password", "request-role-1"));
        inTransaction(() -> accounts.resetPassword(adminId, target.getPublicId(), "reset-password",
                "admin-password", "request-reset-1"));
        assertThat(passwordEncoder.matches("reset-password", find("member_c").getPasswordHash())).isTrue();

        inTransaction(() -> accounts.revokeSessions(adminId, target.getPublicId(),
                "admin-password", "request-revoke-1"));
        IdentityUser afterRevoke = find("member_c");
        assertThat(afterRevoke.getAuthVersion()).isEqualTo(5L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM identity_security_event", Long.class)).isEqualTo(5L);

        inTransaction(() -> accounts.changePassword(adminId, "admin-password", "admin-new-password",
                "request-password-1"));
        assertThat(passwordEncoder.matches("admin-new-password", findByPublicId(adminId).getPasswordHash())).isTrue();
        assertThat(findByPublicId(adminId).getAuthVersion()).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM identity_security_event", Long.class)).isEqualTo(6L);
    }

    @Test
    void administratorCannotDisableOrDemoteSelfAndMutationsRequirePasswordAndVersion() {
        String adminId = createAdmin("admin-c", "admin-password");

        assertThatThrownBy(() -> inTransaction(() -> accounts.changeStatus(adminId, adminId, "disabled", 0,
                "admin-password", "request-self-disable")))
                .hasMessageContaining("管理员不能停用自己的账号");
        assertThatThrownBy(() -> inTransaction(() -> accounts.changeRole(adminId, adminId, "user", 0,
                "admin-password", "request-self-demote")))
                .hasMessageContaining("管理员不能降级自己的账号");
        assertThatThrownBy(() -> inTransaction(() -> accounts.changeStatus(adminId, adminId, "disabled", 0,
                "wrong-password", "request-wrong-password")))
                .hasMessageContaining("请重新验证管理员密码");
        assertThatThrownBy(() -> inTransaction(() -> accounts.changeRole(adminId, adminId, "user", 8,
                "admin-password", "request-stale-version")))
                .hasMessageContaining("账号已被其他请求更新");

        assertThat(findByPublicId(adminId).getStatus()).isEqualTo("active");
        assertThat(findByPublicId(adminId).getRole()).isEqualTo("admin");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM identity_security_event", Long.class)).isZero();
    }

    @Test
    void concurrentAdministratorsCannotDisableEachOtherAndLeaveNoActiveAdmin() throws Exception {
        String first = createAdmin("race_admin_a", "admin-password");
        String second = createAdmin("race_admin_b", "admin-password");
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CountDownLatch(1);
            var a = pool.submit(() -> {
                start.await();
                try {
                    inTransaction(() -> accounts.changeStatus(first, second, "disabled", 0,
                            "admin-password", "race-a"));
                    return true;
                } catch (com.example.learnweave.common.BusinessException expected) { return false; }
            });
            var b = pool.submit(() -> {
                start.await();
                try {
                    inTransaction(() -> accounts.changeStatus(second, first, "disabled", 0,
                            "admin-password", "race-b"));
                    return true;
                } catch (com.example.learnweave.common.BusinessException expected) { return false; }
            });
            start.countDown();
            assertThat(List.of(a.get(15, java.util.concurrent.TimeUnit.SECONDS),
                    b.get(15, java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        }
        assertThat(users.countActiveAdmins()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM identity_security_event", Long.class)).isEqualTo(1L);
    }

    @Test
    void failedSecurityAuditRollsBackCredentialChange() {
        String adminId = createAdmin("rollback_admin", "admin-password");
        assertThatThrownBy(() -> inTransaction(() -> accounts.changePassword(adminId,
                "admin-password", "admin-new-password", "x".repeat(1000))))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        IdentityUser unchanged = findByPublicId(adminId);
        assertThat(unchanged.getAuthVersion()).isZero();
        assertThat(passwordEncoder.matches("admin-password", unchanged.getPasswordHash())).isTrue();
    }
    private String createAdmin(String username, String rawPassword) {
        String publicId = "user_" + UUID.randomUUID().toString().replace("-", "");
        LocalDateTime now = LocalDateTime.now(java.time.ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO identity_user
                    (public_id, username, password_hash, display_name, role, status,
                     auth_version, version, password_changed_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'admin', 'active', 0, 0, ?, ?, ?)
                """, publicId, username, passwordEncoder.encode(rawPassword), username, now, now, now);
        return publicId;
    }

    private IdentityUser find(String username) {
        return users.selectOne(Wrappers.<IdentityUser>lambdaQuery().eq(IdentityUser::getUsername, username));
    }

    private IdentityUser findByPublicId(String publicId) {
        return users.selectOne(Wrappers.<IdentityUser>lambdaQuery().eq(IdentityUser::getPublicId, publicId));
    }

    private void inTransaction(Runnable action) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> action.run());
    }
}



