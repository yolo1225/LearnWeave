package com.example.learnweave.content;

import com.example.learnweave.common.ApiExceptionHandler;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.content.controller.CollectionSourceController;
import com.example.learnweave.content.controller.SourceController;
import com.example.learnweave.content.controller.SourceUploadController;
import com.example.learnweave.content.service.SourceDeletionService;
import com.example.learnweave.content.service.SourceImportService;
import com.example.learnweave.content.service.SourceQueryService;
import com.example.learnweave.identity.dto.IdentityResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.time.Instant;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HTTP 绑定测试，不冒充 Redis 会话或 OSS 联调；业务归属另由真实 MySQL 测试验证。 */
class SourceHttpTest {
    private static final String COLLECTION = "11111111-1111-4111-8111-111111111111";
    private static final String UPLOAD = "22222222-2222-4222-8222-222222222222";
    private static final String VERSION = "33333333-3333-4333-8333-333333333333";
    private static final String JOB = "44444444-4444-4444-8444-444444444444";
    private static final String COMPLETE = "/api/v1/collections/" + COLLECTION + "/source-uploads/" + UPLOAD + "/complete";
    private static final String RETRY = "/api/v1/sources/" + UPLOAD + "/versions/" + VERSION + "/processing-jobs/" + JOB + "/retry";
    private static final String LIST = "/api/v1/collections/" + COLLECTION + "/sources";
    private SourceImportService service;
    private SourceDeletionService deletions;
    private SourceQueryService queries;
    private MockMvc mvc;

    @BeforeEach void setup() {
        service = mock(SourceImportService.class);
        deletions = mock(SourceDeletionService.class);
        queries = mock(SourceQueryService.class);
        mvc = MockMvcBuilders.standaloneSetup(new SourceUploadController(service),
                        new SourceController(service, deletions, queries), new CollectionSourceController(service, deletions))
                .setControllerAdvice(new ApiExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder()
                        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build()))
                .addFilters(new RequestIdFilter()).build();
        var identity = new IdentityResponse("user-a", "alice", "Alice", "user", "active", "learner-a");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(identity, null, List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"impactVersion\":1}", "{\"impactVersion\":null}", "{\"impactVersion\":\"x\",\"owner\":\"other\"}", "[]", "null"})
    void deletionRejectsInvalidConfirmationBeforeBusiness(String body) throws Exception {
        // Confirmation accepts exactly one string; owner is always the authenticated principal.
        mvc.perform(post("/api/v1/sources/"+UPLOAD+"/deletions").contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(deletions);
    }

    @Test void deletionAndUnlinkHaveSeparateRoutesAndPrivateResponses() throws Exception {
        var state = new SourceDeletionService.Status(
                JOB,UPLOAD,"queued","database",0,null,
                java.time.Instant.parse("2026-11-27T00:00:00Z"),java.time.Instant.parse("2026-11-27T00:00:00Z"));
        when(deletions.confirm("user-a",UPLOAD,"a".repeat(64))).thenReturn(state);
        mvc.perform(post("/api/v1/sources/"+UPLOAD+"/deletions").contentType("application/json")
                .content("{\"impactVersion\":\""+"a".repeat(64)+"\"}"))
                .andExpect(status().isAccepted()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.data.deletionId").value(JOB))
                .andExpect(jsonPath("$.data.owner").doesNotExist())
                .andExpect(jsonPath("$.data.objectId").doesNotExist());
        mvc.perform(delete("/api/v1/collections/"+COLLECTION+"/source-links/"+JOB))
                .andExpect(status().isNoContent()).andExpect(header().string("Cache-Control","no-store"));
        verify(deletions).remove("user-a",COLLECTION,JOB);
    }

    @Test void deletionRequiresAuthenticationAndRejectsUnexpectedQuery() throws Exception {
        mvc.perform(get("/api/v1/sources/"+UPLOAD+"/deletion-preview?owner=other"))
                .andExpect(status().isBadRequest());
        SecurityContextHolder.clearContext();
        mvc.perform(get("/api/v1/sources/"+UPLOAD+"/deletion-preview"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(deletions);
    }

    @Test void sourceReadAndDeletionQueriesKeepExistingPathsAndTrustedIdentity() throws Exception {
        // Exercise moved handlers through HTTP, including nested version and deletion IDs.
        String source = "/api/v1/sources/" + UPLOAD;
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        when(service.text("user-a", UPLOAD, VERSION))
                .thenReturn(new SourceImportService.Text(UPLOAD, VERSION, JOB, "synthetic text"));
        when(service.jobStatus("user-a", UPLOAD, VERSION, JOB))
                .thenReturn(new SourceImportService.JobStatus(JOB, "succeeded", 1, null, false, JOB, now));
        when(deletions.preview("user-a", UPLOAD)).thenReturn(new SourceDeletionService.Impact(
                UPLOAD, "a".repeat(64), List.of(COLLECTION), 1, 1, false, List.of("indexes")));
        var cleanup = new SourceDeletionService.Status(JOB, UPLOAD, "queued", "original", 1, null, now, now);
        when(deletions.status("user-a", UPLOAD, JOB)).thenReturn(cleanup);
        when(deletions.retry("user-a", UPLOAD, JOB)).thenReturn(cleanup);
        mvc.perform(get(source + "/versions/" + VERSION + "/text"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.text").value("synthetic text"))
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(source + "/versions/" + VERSION + "/processing-jobs/" + JOB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.jobId").value(JOB));
        mvc.perform(get(source + "/deletion-preview"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.collectionIds[0]").value(COLLECTION));
        mvc.perform(get(source + "/deletions/" + JOB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.stage").value("original"));
        mvc.perform(post(source + "/deletions/" + JOB + "/retry").contentType("application/json").content("{}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.data.deletionId").value(JOB));
        verify(service).text("user-a", UPLOAD, VERSION);
        verify(service).jobStatus("user-a", UPLOAD, VERSION, JOB);
        verify(deletions).preview("user-a", UPLOAD);
        verify(deletions).status("user-a", UPLOAD, JOB);
        verify(deletions).retry("user-a", UPLOAD, JOB);
    }

    @Test void uploadRegistrationRetainsPreparationAndStatusRoutes() throws Exception {
        // An upload registration exists before source creation and keeps its collection-scoped URL.
        String path = "/api/v1/collections/" + COLLECTION + "/source-uploads";
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        var prepared = new SourceImportService.Prepared(UPLOAD, now, now,
                new com.example.learnweave.content.storage.SourceFileStorage.UploadGrant(
                        "PUT", "https://example.invalid/upload", java.util.Map.of()));
        when(service.prepare("user-a", COLLECTION, "1234567890123456", "a.txt", 1L))
                .thenReturn(new SourceImportService.Preparation(prepared, false));
        when(service.uploadStatus("user-a", COLLECTION, UPLOAD))
                .thenReturn(new SourceImportService.UploadStatus("receiving", now, now, null,
                        false, "none", now));
        mvc.perform(post(path).contentType("application/json").header("Idempotency-Key", "1234567890123456")
                .content("{\"fileName\":\"a.txt\",\"byteSize\":1,\"externalProcessingConsent\":false}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.uploadId").value(UPLOAD))
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(path + "/" + UPLOAD)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("receiving"));
        verify(service).prepare("user-a", COLLECTION, "1234567890123456", "a.txt", 1L);
        verify(service).uploadStatus("user-a", COLLECTION, UPLOAD);
    }

    @Test void cancelRequiresEmptyJsonAndUsesAuthenticatedOwner() throws Exception {
        String path = "/api/v1/collections/" + COLLECTION + "/source-uploads/" + UPLOAD + "/cancel";
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        when(service.cancelUpload("user-a", COLLECTION, UPLOAD)).thenReturn(
                new SourceImportService.UploadStatus("cancelled", now, now, null,
                        true, "pending", now));
        mvc.perform(post(path).contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.state").value("cancelled"))
                .andExpect(jsonPath("$.data.slotReleased").value(true))
                .andExpect(jsonPath("$.data.cleanupState").value("pending"))
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post(path).contentType("application/json").content("{\"owner\":\"user-b\"}"))
                .andExpect(status().isBadRequest());
        verify(service).cancelUpload("user-a", COLLECTION, UPLOAD);
        verifyNoMoreInteractions(service);
    }

    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    @ParameterizedTest
    @ValueSource(strings = {"{\"extra\":1}", "{\"extra\":null}", "[]", "[{}]", "null", "1", "\"text\"", "{", ""})
    void completeAndRetryRejectNonEmptyOrNonObjectBodiesBeforeBusiness(String body) throws Exception {
        for (String path : List.of(COMPLETE, RETRY)) {
            mvc.perform(post(path).contentType("application/json").content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        }
        verifyNoInteractions(service);
    }

    @Test void emptyObjectDelegatesUsingTrustedIdentityAndPreservesStatus() throws Exception {
        var published = new SourceImportService.Published(UPLOAD, VERSION, false,
                new SourceImportService.Processing(JOB, "/status"));
        when(service.complete("user-a", COLLECTION, UPLOAD))
                .thenReturn(new SourceImportService.Completion(201, published));
        when(service.retry("user-a", UPLOAD, VERSION, JOB)).thenReturn(new SourceImportService.Retry("next", JOB));
        mvc.perform(post(COMPLETE).contentType("application/json").content("{}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.sourceId").value(UPLOAD))
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post(RETRY).contentType("application/json").content("{}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.data.retryOfJobId").value(JOB));
        verify(service).complete("user-a", COLLECTION, UPLOAD);
        verify(service).retry("user-a", UPLOAD, VERSION, JOB);
    }

    @Test void wrongContentTypeAndExtraQueryDoNotReachBusiness() throws Exception {
        mvc.perform(post(COMPLETE).contentType("text/plain").content("{}"))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(post(RETRY).contentType("application/json").content("{}").param("force", "true"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test void listUsesDefaultPageSizeAndDoesNotRequireOss() throws Exception {
        when(service.listSources("user-a", COLLECTION, 20, null))
                .thenReturn(new SourceImportService.SourcePage(List.of(), null));
        mvc.perform(get(LIST)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(service).listSources("user-a", COLLECTION, 20, null);
    }

    @Test void listWireSummaryKeepsUnknownOriginalStateAndExcludesPrivateContent() throws Exception {
        var summary = new SourceImportService.SourceSummary(UPLOAD, "sample.txt", "file", "text/plain", "txt",
                12, Instant.parse("2026-11-26T00:00:00Z"), null, null, true, false, false, true);
        var item = new SourceImportService.SourceItem("source", JOB, summary,
                Instant.parse("2026-11-26T00:00:01Z"), VERSION, 1);
        when(service.listSources("user-a", COLLECTION, 20, null))
                .thenReturn(new SourceImportService.SourcePage(List.of(item), null));
        mvc.perform(get(LIST)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].source.isCurrentVersion").value(true))
                .andExpect(jsonPath("$.data.items[0].source.readable").value(true))
                .andExpect(jsonPath("$.data.items[0].source.searchable").value(false))
                .andExpect(jsonPath("$.data.items[0].source.originalAvailable").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.items[0].selectedVersionId").value(VERSION))
                .andExpect(jsonPath("$.data.items[0].source.owner").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].source.text").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].source.storageKey").doesNotExist());
    }

    @Test void listRejectsDuplicateUnknownAndMalformedParameters() throws Exception {
        mvc.perform(get(LIST).param("limit", "1", "2")).andExpect(status().isBadRequest());
        mvc.perform(get(LIST).param("owner", "user-b")).andExpect(status().isBadRequest());
        mvc.perform(get(LIST).param("limit", "many")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/collections/not-a-uuid/sources")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test void unauthenticatedListIsRejected() throws Exception {
        SecurityContextHolder.clearContext();
        mvc.perform(get(LIST)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test void sourceDetailUsesTrustedOwnerAndRejectsUnknownQuery() throws Exception {
        var summary = new SourceImportService.SourceSummary(UPLOAD, "a.txt", "file", "text/plain", "txt",
                3, Instant.parse("2026-11-27T00:00:00Z"), null, null, false, false, false, true);
        when(queries.detail("user-a", UPLOAD)).thenReturn(new SourceQueryService.Detail(
                summary, VERSION, null, null, "not_requested"));
        mvc.perform(get("/api/v1/sources/" + UPLOAD)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sourceVersionId").value(VERSION))
                .andExpect(jsonPath("$.data.indexing").value("not_requested"))
                .andExpect(jsonPath("$.data.uploadId").doesNotExist())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/v1/sources/" + UPLOAD).param("owner", "user-b"))
                .andExpect(status().isBadRequest());
        verify(queries).detail("user-a", UPLOAD);
    }

    @Test void originalDownloadIsPrivateAttachmentAndDoesNotExposeStorageId() throws Exception {
        var plan = new SourceQueryService.DownloadPlan(UPLOAD, VERSION,
                "55555555-5555-4555-8555-555555555555", "测试 file.txt", "text/plain", 12, 1);
        when(queries.prepareOriginal("user-a", UPLOAD, VERSION)).thenReturn(plan);
        mvc.perform(get("/api/v1/sources/" + UPLOAD + "/versions/" + VERSION + "/original"))
                .andExpect(status().isOk()).andExpect(header().longValue("Content-Length", 12))
                .andExpect(header().string("Content-Type", "text/plain"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("55555555"))));
        verify(queries).prepareOriginal("user-a", UPLOAD, VERSION);
    }

    @Test void prepareRejectsUnknownFieldsAndMissingIdempotencyHeader() throws Exception {
        String path = "/api/v1/collections/" + COLLECTION + "/source-uploads";
        mvc.perform(post(path).contentType("application/json").header("Idempotency-Key", "1234567890123456")
                        .content("{\"fileName\":\"a.txt\",\"byteSize\":1,\"owner\":\"user-b\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).contentType("application/json").content("{\"fileName\":\"a.txt\",\"byteSize\":1}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
