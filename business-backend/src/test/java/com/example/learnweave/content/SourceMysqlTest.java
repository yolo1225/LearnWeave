package com.example.learnweave.content;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.dto.SourceProcessingResult;
import com.example.learnweave.content.mapper.SourceMapper;
import com.example.learnweave.content.processing.SourceProcessorRegistry;
import com.example.learnweave.content.processing.Utf8TextProcessor;
import com.example.learnweave.content.service.SourceImportService;
import com.example.learnweave.content.service.SourceProcessingResultService;
import com.example.learnweave.content.service.impl.*;
import com.example.learnweave.content.storage.SourceFileStorage;
import com.example.learnweave.content.task.SourceProcessingDispatcher;
import com.example.learnweave.content.task.SourceUploadCleanup;
import org.apache.ibatis.session.Configuration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 真实 MySQL、真实迁移/Mapper/事务；OSS 用受控替身，不访问用户业务库。 */
@EnabledIfEnvironmentVariable(named = "LW_MYSQL_TEST_URL", matches = ".+")
class SourceMysqlTest {
    private String database;
    private DriverManagerDataSource admin;
    private JdbcTemplate jdbc;
    private SourceMapper mapper;
    private com.example.learnweave.content.mapper.SourceDeletionMapper deletionMapper;
    private JdbcTransactionManager manager;
    private SourceImportServiceImpl service;
    private SourceProcessingResultService results;
    private MemoryStorage storage;
    private String owner;
    private String collection;

    @BeforeEach void setup() throws Exception {
        String url = System.getenv("LW_MYSQL_TEST_URL");
        // 仅接受服务器根 URL；不把外部传入的业务数据库当作可清理对象。
        if (!url.matches("jdbc:mysql://[^/]+/")) throw new IllegalArgumentException("Expected server-root JDBC URL");
        admin = new DriverManagerDataSource(url, System.getenv("LW_MYSQL_TEST_USER"),
                System.getenv("LW_MYSQL_TEST_PASSWORD"));
        database = "lw_source_test_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(admin).execute("CREATE DATABASE `" + database + "` CHARACTER SET utf8mb4");
        var dataSource = new DriverManagerDataSource(url + database + "?connectionTimeZone=UTC",
                System.getenv("LW_MYSQL_TEST_USER"), System.getenv("LW_MYSQL_TEST_PASSWORD"));
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .validateMigrationNaming(true).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        manager = new JdbcTransactionManager(dataSource);
        var configuration = new Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(SourceMapper.class);
        configuration.addMapper(com.example.learnweave.content.mapper.SourceDeletionMapper.class);
        var factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setConfiguration(configuration);
        // 与应用 mapper-locations 一致，验证真实 XML 解析、绑定及构造映射。
        factory.setMapperLocations(new PathMatchingResourcePatternResolver()
                .getResources("classpath*:mapper/**/*.xml"));
        mapper = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject())).getMapper(SourceMapper.class);
        deletionMapper = new SqlSessionTemplate(factory.getObject()).getMapper(com.example.learnweave.content.mapper.SourceDeletionMapper.class);
        storage = new MemoryStorage();
        service = service(mapper);
        // 使用实际 Spring 事务代理，验证发布失败时确实回滚，而不是测试中手工包事务。
        var proxy = new ProxyFactory(new SourceProcessingResultServiceImpl(mapper));
        proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        results = (SourceProcessingResultService) proxy.getProxy();
        owner = addOwner();
        collection = addCollection(owner);
    }

    @AfterEach void cleanup() {
        if (database != null && database.matches("lw_source_test_[a-f0-9]{32}")) {
            // 只删除本测试随机创建的数据库，不删除传入 URL 中的任何数据库。
            new JdbcTemplate(admin).execute("DROP DATABASE IF EXISTS `" + database + "`");
        }
    }

    private SourceImportServiceImpl service(SourceMapper mapper) {
        var json = JsonMapper.builder().build();
        return new SourceImportServiceImpl(mapper, new SourceAcceptancePolicy(), storage, manager,
                json, new SourceListCursor(SourceListCursorTest.testAuth(), json));
    }

    private String addOwner() {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO identity_user(public_id,username,password_hash,display_name,
                    password_changed_at,created_at,updated_at)
                VALUES(?,?,?, ?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, id, id.replace("-", ""), "test-not-used-for-login", "synthetic");
        return id;
    }

    private String addCollection(String owner) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO learning_collection(collection_public_id,owner_user_public_id,name,created_at,updated_at)
                VALUES(?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, id, owner, "synthetic");
        return id;
    }

    private SourceImportService.Prepared prepare(String collection, String name, byte[] bytes) {
        var upload = service.prepare(owner, collection, UUID.randomUUID().toString(), name, bytes.length).data();
        storage.objects.put(UUID.fromString(upload.uploadId()), bytes);
        return upload;
    }

    private SourceImportService.Published publish(String collection, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return service.complete(owner, collection, prepare(collection, "sample.txt", bytes).uploadId()).data();
    }

    private SourceProcessingDispatcher dispatcher() {
        return new SourceProcessingDispatcher(mapper, storage,
                new SourceProcessorRegistry(List.of(new Utf8TextProcessor())), results, manager);
    }

    @Test void migrationsAndImportProcessReadRoundTrip() {
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history ORDER BY installed_rank", String.class))
                .contains("1", "2", "3", "4", "5", "6", "7", "8", "9");
        byte[] bytes = "甲\r\n😀乙".getBytes(StandardCharsets.UTF_8);
        var ticket = prepare(collection, "sample.txt", bytes);
        var completion = service.complete(owner, collection, ticket.uploadId());
        var data = completion.data();
        assertThat(service.complete(owner, collection, ticket.uploadId())).isEqualTo(completion);
        assertThat(completion.status()).isEqualTo(201);
        assertThat(service.listSources(owner, collection, 20, null).items().getFirst().source().readable()).isFalse();
        // 新建调度对象代表新进程只依赖持久任务，不依赖 prepare 的内存回调。
        dispatcher().run();
        assertThat(service.text(owner, data.sourceId(), data.sourceVersionId()).text()).isEqualTo("甲\n😀乙");
        var summary = service.listSources(owner, collection, 20, null).items().getFirst();
        assertThat(summary.selectedVersionId()).isEqualTo(data.sourceVersionId());
        assertThat(summary.source().readable()).isTrue();
        assertThat(summary.source().searchable()).isFalse();
        assertThat(summary.source().originalAvailable()).isNull();
        assertThat(storage.objects).hasSize(1);
    }

    @Test void listPaginationHandlesEqualTimestampsAndEnforcesOwnerAndCursorScope() {
        var one = publish(collection, "one");
        publish(collection, "two");
        publish(collection, "three");
        // 故意让时间相同，确保次排序 link_id 参与游标，而非只按时间翻页。
        jdbc.update("UPDATE content_collection_sources SET created_at='2026-11-26 00:00:00.123456'");
        var first = service.listSources(owner, collection, 1, null);
        var second = service.listSources(owner, collection, 1, first.nextCursor());
        var third = service.listSources(owner, collection, 1, second.nextCursor());
        assertThat(Set.of(first.items().getFirst().linkId(), second.items().getFirst().linkId(),
                third.items().getFirst().linkId())).hasSize(3);
        assertThat(third.nextCursor()).isNull();
        assertThat(service.listSources(owner, addCollection(owner), 20, null).items()).isEmpty();
        String stranger = addOwner();
        assertBusiness("COLLECTION_NOT_FOUND", () -> service.listSources(stranger, collection, 1, null));
        assertBusiness("CONTENT_NOT_FOUND", () -> service.text(stranger, one.sourceId(), one.sourceVersionId()));
        assertBusiness("INVALID_CURSOR", () -> service.listSources(owner, addCollection(owner), 1, first.nextCursor()));
        assertBusiness("INVALID_CURSOR", () -> service.listSources(owner, collection, 2, first.nextCursor()));
        assertBusiness("INVALID_REQUEST", () -> service.listSources(owner, collection, 51, null));
    }

    @Test void concurrentDuplicateConfirmationSettlesOnceAndCleanupPreservesFormalObject() throws Exception {
        String otherCollection = addCollection(owner);
        byte[] bytes = "same-content".getBytes(StandardCharsets.UTF_8);
        var first = prepare(collection, "first.txt", bytes);
        var second = prepare(otherCollection, "second.txt", bytes);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Future<SourceImportService.Completion> a = executor.submit(() -> {
                start.await(); return service.complete(owner, collection, first.uploadId());
            });
            Future<SourceImportService.Completion> b = executor.submit(() -> {
                start.await(); return service.complete(owner, otherCollection, second.uploadId());
            });
            start.countDown();
            assertThat(a.get(10, TimeUnit.SECONDS).data().sourceId())
                    .isEqualTo(b.get(10, TimeUnit.SECONDS).data().sourceId());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_source_objects", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_collection_sources", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT used_bytes FROM content_storage_usage WHERE owner=?", Long.class, owner))
                .isEqualTo(bytes.length);
        assertThat(jdbc.queryForObject("SELECT reserved_bytes FROM content_storage_usage WHERE owner=?", Long.class, owner))
                .isZero();
        jdbc.update("UPDATE content_file_uploads SET next_cleanup_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE state='cleaning'");
        new SourceUploadCleanup(mapper, storage, manager).sweep();
        assertThat(storage.objects).hasSize(1);
        dispatcher().run();
        var entry = service.listSources(owner, collection, 20, null).items().getFirst();
        assertThat(service.text(owner, entry.source().sourceId(), entry.selectedVersionId()).text()).isEqualTo("same-content");
    }

    @Test void publicationFailureRollsBackSourceAndUsageButLeavesRecoverableTicket() {
        byte[] bytes = "recover".getBytes(StandardCharsets.UTF_8);
        var ticket = prepare(collection, "sample.txt", bytes);
        var failingMapper = spy(mapper);
        doThrow(new IllegalStateException("synthetic publication failure"))
                .when(failingMapper).finish(anyLong(), anyString(), anyInt(), anyString());
        assertThatThrownBy(() -> service(failingMapper).complete(owner, collection, ticket.uploadId()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_sources", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_processing_jobs", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT used_bytes FROM content_storage_usage WHERE owner=?", Long.class, owner)).isZero();
        assertThat(jdbc.queryForObject("SELECT reserved_bytes FROM content_storage_usage WHERE owner=?", Long.class, owner))
                .isEqualTo(bytes.length);
        assertThat(service.uploadStatus(owner, collection, ticket.uploadId()).state()).isEqualTo("receiving");
        assertThat(service.complete(owner, collection, ticket.uploadId()).status()).isEqualTo(201);
    }

    @Test void invalidSecondBlockRollsBackWholeResultAndExpiredWorkerCannotPublish() {
        var data = publish(collection, "ab");
        String token = UUID.randomUUID().toString();
        var work = new TransactionTemplate(manager).execute(status -> {
            var row = mapper.next();
            assertThat(mapper.start(row.id(), token)).isEqualTo(1);
            return row;
        });
        var result = new SourceProcessingResult("source-processing-1", work.jobPublic(), work.versionPublic(),
                work.attempt() + 1, token, work.processorVersion(), work.configHash(), List.of(
                new SourceProcessingResult.Block("duplicate", 0, "a", new SourceProcessingResult.TextLocator(0, 1)),
                new SourceProcessingResult.Block("duplicate", 1, "b", new SourceProcessingResult.TextLocator(1, 2))));
        assertThatThrownBy(() -> results.publish(work, token, result)).isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_parsing_revisions", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_parsing_blocks", Long.class)).isZero();
        assertBusiness("SOURCE_NOT_READABLE", () -> service.text(owner, data.sourceId(), data.sourceVersionId()));
        jdbc.update("UPDATE content_processing_jobs SET lease_until=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE id=?", work.id());
        mapper.recover();
        results.publish(work, token, result);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_parsing_revisions", Long.class)).isZero();
        var retry = service.retry(owner, data.sourceId(), data.sourceVersionId(), data.processing().jobId());
        assertThat(service.retry(owner, data.sourceId(), data.sourceVersionId(), data.processing().jobId())).isEqualTo(retry);
        dispatcher().run();
        assertThat(service.text(owner, data.sourceId(), data.sourceVersionId()).text()).isEqualTo("ab");
        assertThat(service.jobStatus(owner, data.sourceId(), data.sourceVersionId(), data.processing().jobId()).state())
                .isEqualTo("failed");
    }

    @Test void invalidUtf8RetainsOriginalAndSourceWithExplicitTaskFailure() {
        byte[] bytes = {(byte) 0xC3, 0x28};
        var ticket = prepare(collection, "invalid.txt", bytes);
        var data = service.complete(owner, collection, ticket.uploadId()).data();
        dispatcher().run();
        var task = service.jobStatus(owner, data.sourceId(), data.sourceVersionId(), data.processing().jobId());
        assertThat(task.state()).isEqualTo("failed");
        assertThat(task.failureCode()).isEqualTo("INVALID_TEXT");
        assertThat(task.retryable()).isFalse();
        assertThat(service.listSources(owner, collection, 20, null).items()).hasSize(1);
        assertThat(storage.objects).hasSize(1);
        assertBusiness("JOB_NOT_RETRYABLE", () -> service.retry(owner, data.sourceId(), data.sourceVersionId(), task.jobId()));
    }

    private com.example.learnweave.content.service.SourceDeletionService deletionService() {
        // Recreating the service simulates losing all in-memory scheduler state.
        return new SourceDeletionServiceImpl(deletionMapper, mapper, storage, manager);
    }

    private void makeOriginalDue() {
        // Avoid sleeping through the signed-upload safety window in integration tests.
        jdbc.update("UPDATE content_file_uploads SET confirm_by=UTC_TIMESTAMP(6)-INTERVAL 3 MINUTE");
        jdbc.update("UPDATE content_source_deletions SET next_attempt_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND");
    }

    @Test void unlinkOnlyRemovesOneMembershipAndDuplicateImportCanRelink() {
        var data = publish(collection, "unlink me");
        String other = addCollection(owner);
        assertThat(publish(other, "unlink me").sourceId()).isEqualTo(data.sourceId());
        dispatcher().run();
        var link = service.listSources(owner, collection, 20, null).items().getFirst().linkId();
        deletionService().remove(owner, collection, link);
        deletionService().remove(owner, collection, link);
        assertThat(service.listSources(owner, collection, 20, null).items()).isEmpty();
        assertThat(service.listSources(owner, other, 20, null).items()).hasSize(1);
        assertThat(service.text(owner, data.sourceId(), data.sourceVersionId()).text()).isEqualTo("unlink me");
        assertThat(publish(collection, "unlink me").sourceId()).isEqualTo(data.sourceId());
        assertThat(storage.objects).isNotEmpty();
        assertBusiness("CONTENT_NOT_FOUND", () -> deletionService().remove(addOwner(), collection, link));
    }

    @Test void deletionRevokesImmediatelyCleansDurablyAndReimportGetsIndependentIdentity() {
        var data = publish(collection, "original");
        dispatcher().run();
        var api = deletionService();
        var preview = api.preview(owner, data.sourceId());
        assertThat(preview.collectionIds()).containsExactly(collection);
        assertThat(preview.parsingRevisions()).isEqualTo(1);
        String stranger = addOwner();
        assertBusiness("CONTENT_NOT_FOUND", () -> api.preview(stranger, data.sourceId()));
        var job = api.confirm(owner, data.sourceId(), preview.impactVersion());
        assertThat(api.confirm(owner, data.sourceId(), preview.impactVersion()).deletionId()).isEqualTo(job.deletionId());
        assertBusiness("CONTENT_NOT_FOUND", () -> api.status(stranger, data.sourceId(), job.deletionId()));
        assertBusiness("CONTENT_NOT_FOUND", () -> service.text(owner, data.sourceId(), data.sourceVersionId()));
        assertBusiness("CONTENT_NOT_FOUND", () -> service.retry(owner, data.sourceId(), data.sourceVersionId(), data.processing().jobId()));
        assertThat(service.listSources(owner, collection, 20, null).items()).isEmpty();
        assertBusiness("SOURCE_DELETION_PENDING", () -> publish(collection, "original"));
        api.cleanNext();
        assertThat(api.status(owner, data.sourceId(), job.deletionId()).stage()).isEqualTo("original");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_parsing_blocks", Long.class)).isZero();
        assertThat(storage.objects).isNotEmpty(); // Raw deletion waits for upload authorization expiry.
        makeOriginalDue();
        deletionService().cleanNext();
        assertThat(api.status(owner, data.sourceId(), job.deletionId()).state()).isEqualTo("succeeded");
        assertThat(jdbc.queryForObject("SELECT used_bytes FROM content_storage_usage WHERE owner=?", Long.class, owner)).isZero();
        var replacement = publish(collection, "changed");
        assertThat(replacement.sourceId()).isNotEqualTo(data.sourceId());
        assertThat(publish(collection, "original").sourceId()).isNotEqualTo(data.sourceId());
        assertBusiness("CONTENT_NOT_FOUND", () -> service.text(owner, data.sourceId(), data.sourceVersionId()));
    }

    @Test void changedImpactRequiresAnotherPreviewEvenWhenDependencyCountMatches() {
        var data = publish(collection, "impact");
        var api = deletionService();
        var preview = api.preview(owner, data.sourceId());
        String link = service.listSources(owner, collection, 20, null).items().getFirst().linkId();
        api.remove(owner, collection, link);
        publish(collection, "impact");
        assertBusiness("DELETE_IMPACT_CHANGED", () -> api.confirm(owner, data.sourceId(), preview.impactVersion()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_source_deletions", Long.class)).isZero();
        assertThat(api.preview(owner, data.sourceId()).impactVersion()).isNotEqualTo(preview.impactVersion());
    }

    @Test void lateProcessingResultCannotRecreateDeletedBody() {
        var data = publish(collection, "late");
        String token = UUID.randomUUID().toString();
        var work = new TransactionTemplate(manager).execute(status -> {
            var row = mapper.next();
            mapper.start(row.id(), token);
            return row;
        });
        var result = new Utf8TextProcessor().process(new com.example.learnweave.content.dto.SourceProcessingInput(
                work.jobPublic(),work.versionPublic(),work.attempt()+1,token,work.mediaType(),
                work.processorVersion(),work.configHash(),"late".getBytes(StandardCharsets.UTF_8)));
        var api = deletionService();
        api.confirm(owner, data.sourceId(), api.preview(owner, data.sourceId()).impactVersion());
        results.publish(work, token, result);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_parsing_revisions", Long.class)).isZero();
        api.cleanNext();
        results.publish(work, token, result);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_parsing_blocks", Long.class)).isZero();
        assertThat(mapper.next()).isNull();
    }

    @Test void cleanupFailureIsObservableBlockedRetryIsIdempotentAndRefundHappensOnce() {
        var data = publish(collection, "failure");
        var api = deletionService();
        var job = api.confirm(owner, data.sourceId(), api.preview(owner, data.sourceId()).impactVersion());
        api.cleanNext();
        makeOriginalDue();
        storage.failDelete = true;
        for (int i=0;i<5;i++) {
            api.cleanNext();
            makeOriginalDue();
        }
        assertThat(api.status(owner,data.sourceId(),job.deletionId()).state()).isEqualTo("blocked");
        assertThat(api.status(owner,data.sourceId(),job.deletionId()).failureCode()).isEqualTo("CLEANUP_UNAVAILABLE");
        assertBusiness("CONTENT_NOT_FOUND", () -> service.text(owner,data.sourceId(),data.sourceVersionId()));
        storage.failDelete = false;
        api.retry(owner,data.sourceId(),job.deletionId());
        api.retry(owner,data.sourceId(),job.deletionId());
        deletionService().cleanNext();
        api.cleanNext();
        assertThat(api.status(owner,data.sourceId(),job.deletionId()).state()).isEqualTo("succeeded");
        assertThat(jdbc.queryForObject("SELECT used_bytes FROM content_storage_usage WHERE owner=?", Long.class, owner)).isZero();
    }

    @Test void sharedOriginalSurvivesUntilLastSourceAndExpiredDeletionLeaseRecovers() {
        var data = publish(collection,"shared");
        byte[] bytes = "shared".getBytes(StandardCharsets.UTF_8);
        var md = service.complete(owner,collection,prepare(collection,"shared.md",bytes).uploadId()).data();
        dispatcher().run();
        dispatcher().run();
        var api = deletionService();
        assertThat(api.preview(owner,data.sourceId()).sharedOriginal()).isTrue();
        var first = api.confirm(owner,data.sourceId(),api.preview(owner,data.sourceId()).impactVersion());
        api.cleanNext();
        assertThat(api.status(owner,data.sourceId(),first.deletionId()).state()).isEqualTo("succeeded");
        assertThat(service.text(owner,md.sourceId(),md.sourceVersionId()).text()).isEqualTo("shared");
        assertThat(jdbc.queryForObject("SELECT used_bytes FROM content_storage_usage WHERE owner=?",Long.class,owner)).isEqualTo(bytes.length);
        var second = api.confirm(owner,md.sourceId(),api.preview(owner,md.sourceId()).impactVersion());
        api.cleanNext();
        makeOriginalDue();
        jdbc.update("UPDATE content_source_deletions SET state='running',lease_token='lost-worker',lease_until=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE public_id=?",second.deletionId());
        deletionService().cleanNext();
        assertThat(api.status(owner,md.sourceId(),second.deletionId()).state()).isEqualTo("succeeded");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_source_objects",Long.class)).isZero();
    }

    @Test void databaseCleanupRollsBackAsAUnitAndCanResume() {
        var data = publish(collection,"atomic cleanup");
        dispatcher().run();
        var api = deletionService();
        var job = api.confirm(owner,data.sourceId(),api.preview(owner,data.sourceId()).impactVersion());
        var broken = spy(deletionMapper);
        doThrow(new IllegalStateException("synthetic database failure")).when(broken).admissions(anyLong());
        new SourceDeletionServiceImpl(broken,mapper,storage,manager).cleanNext();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_parsing_blocks",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_collection_sources",Long.class)).isEqualTo(1);
        assertThat(api.status(owner,data.sourceId(),job.deletionId()).failureCode()).isEqualTo("CLEANUP_UNAVAILABLE");
        assertBusiness("CONTENT_NOT_FOUND", () -> service.text(owner,data.sourceId(),data.sourceVersionId()));
        makeOriginalDue();
        api.cleanNext();
        makeOriginalDue();
        api.cleanNext();
        assertThat(api.status(owner,data.sourceId(),job.deletionId()).state()).isEqualTo("succeeded");
    }

    @Test void concurrentCleanupWorkersRefundExactlyOnce() throws Exception {
        var data = publish(collection,"parallel cleanup");
        var api = deletionService();
        var job = api.confirm(owner,data.sourceId(),api.preview(owner,data.sourceId()).impactVersion());
        api.cleanNext();
        makeOriginalDue();
        try (var executor = Executors.newFixedThreadPool(2)) {
            // Independent services and transactions share only the persistent queue and storage.
            var gate = new CountDownLatch(1);
            var one = executor.submit(() -> { gate.await(); deletionService().cleanNext(); return null; });
            var two = executor.submit(() -> { gate.await(); deletionService().cleanNext(); return null; });
            gate.countDown();
            one.get(10,TimeUnit.SECONDS);
            two.get(10,TimeUnit.SECONDS);
        }
        assertThat(api.status(owner,data.sourceId(),job.deletionId()).state()).isEqualTo("succeeded");
        assertThat(jdbc.queryForObject("SELECT used_bytes FROM content_storage_usage WHERE owner=?",Long.class,owner)).isZero();
    }

    private static void assertBusiness(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo(code));
    }

    private static class MemoryStorage implements SourceFileStorage {
        final Map<UUID, byte[]> objects = new ConcurrentHashMap<>();
        boolean failDelete;
        @Override public UploadGrant signPut(UUID id, long size, Instant expiry) {
            return new UploadGrant("PUT", "https://example.invalid/" + id, Map.of());
        }
        @Override public long headSize(UUID id) { return objects.get(id).length; }
        @Override public <T> T read(UUID id, ObjectReader<T> reader) {
            try (var stream = new ByteArrayInputStream(objects.get(id))) {
                return reader.read(stream);
            } catch (IOException error) {
                throw new IllegalStateException("synthetic read failed", error);
            }
        }
        @Override public void deleteCandidate(UUID id) {
            if (failDelete) throw new IllegalStateException("synthetic storage failure");
            objects.remove(id);
        }
    }
}
