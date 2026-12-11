package com.example.learnweave.content.service.impl;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.mapper.SourceDeletionMapper;
import com.example.learnweave.content.mapper.SourceDeletionMapper.Job;
import com.example.learnweave.content.mapper.SourceMapper;
import com.example.learnweave.content.service.SourceDeletionService;
import com.example.learnweave.content.storage.SourceFileStorage;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class SourceDeletionServiceImpl implements SourceDeletionService {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.example.learnweave.content.service.SourceIndexService indexes;
    private final SourceDeletionMapper deletions;
    private final SourceMapper sources;
    private final SourceFileStorage storage;
    private final TransactionTemplate tx;

    public SourceDeletionServiceImpl(SourceDeletionMapper deletions, SourceMapper sources,
                                     SourceFileStorage storage, PlatformTransactionManager manager) {
        this.deletions = deletions;
        this.sources = sources;
        this.storage = storage;
        this.tx = new TransactionTemplate(manager);
    }

    @Override public void remove(String owner, String collection, String link) {
        tx.executeWithoutResult(status -> {
            ownerLock(owner);
            Long id = sources.lockCollection(owner, collection);
            if (id == null) throw missing();
            // Link UUID identifies this membership; repeated removal is harmless.
            deletions.unlink(id, link);
        });
    }

    @Override public Impact preview(String owner, String source) {
        return tx.execute(status -> {
            ownerLock(owner);
            var root = activeRoot(owner, source);
            return new Impact(source, digest(source, root.epoch(), deletions.impact(root.id())),
                    deletions.collections(root.id()), deletions.jobs(root.id()),
                    deletions.revisions(root.id()), deletions.shared(root.id()) > 0,
                    indexes==null?List.of("indexes", "routes", "notes", "generatedResources", "exports", "backupReplay"):
                            List.of("routes", "notes", "generatedResources", "exports", "backupReplay"));
        });
    }

    @Override public Status confirm(String owner, String source, String impactVersion) {
        if (impactVersion == null || !impactVersion.matches("[0-9a-f]{64}")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请先预览删除影响");
        }
        return tx.execute(status -> {
            ownerLock(owner);
            var root = deletions.root(owner, source);
            if (root == null) throw missing();
            // Response loss must return the original deletion, never create another command.
            var existing = deletions.job(owner, source);
            if (existing != null) return view(existing);
            if (!"active".equals(root.lifecycle())) throw missing();
            String current = digest(source, root.epoch(), deletions.impact(root.id()));
            if (!current.equals(impactVersion)) {
                throw new BusinessException(HttpStatus.CONFLICT, "DELETE_IMPACT_CHANGED", "影响已变化，请重新预览并确认");
            }
            deletions.revoke(root.id());
            if(indexes!=null)indexes.revoke(source);
            deletions.cancel(root.id());
            deletions.enqueue(UUID.randomUUID().toString(), root.id());
            return view(deletions.job(owner, source));
        });
    }

    @Override public Status status(String owner, String source, String deletion) {
        var job = deletions.job(owner, source);
        if (job == null || !job.publicId().equals(deletion)) throw missing();
        return view(job);
    }

    @Override public Status retry(String owner, String source, String deletion) {
        return tx.execute(status -> {
            ownerLock(owner);
            if (deletions.root(owner, source) == null) throw missing();
            var job = deletions.job(owner, source);
            if (job == null || !job.publicId().equals(deletion)) throw missing();
            // Repeated retry returns the same durable job, including running/succeeded.
            deletions.retry(job.id());
            return view(deletions.job(owner, source));
        });
    }

    @Override public void cleanNext() {
        var candidate = deletions.due();
        if (candidate == null) return;
        String token = UUID.randomUUID().toString();
        Job job = tx.execute(status -> {
            cleanupLock(candidate);
            if (deletions.claim(candidate.id(), token) != 1) return null;
            return deletions.job(candidate.owner(), candidate.sourcePublicId());
        });
        if (job == null) return;
        try {
            if ("database".equals(job.stage())) {
                // 事务外先清所有索引尝试，外部失败/迟到窗口未退场时保持删除进行中。
                if(indexes!=null && !indexes.cleanSource(job.sourcePublicId()))return;
                var pdfArtifacts=deletions.pdfArtifacts(job.sourceId());
                for(var artifact:pdfArtifacts) storage.deleteArtifact(UUID.fromString(artifact.uploadId()),
                        UUID.fromString(artifact.jobPublic()),UUID.fromString(artifact.artifactId()));
                tx.executeWithoutResult(status -> {
                    cleanupLock(job);
                    if (deletions.fence(job.id(), token) == null) return;
                    var original = deletions.original(job.sourceId());
                    if (original == null) throw new IllegalStateException("DELETE_ORIGINAL_MISSING");
                    long usedArtifactBytes=pdfArtifacts.stream().filter(a->"available".equals(a.state()))
                            .mapToLong(SourceDeletionMapper.PdfArtifactToDelete::byteSize).sum();
                    long reservedArtifactBytes=pdfArtifacts.stream().filter(a->!"available".equals(a.state()))
                            .mapToLong(SourceDeletionMapper.PdfArtifactToDelete::byteSize).sum();
                    deletions.deletePdfReviewPages(job.sourceId());
                    deletions.deletePdfReviewCandidates(job.sourceId());
                    deletions.deletePdfArtifacts(job.sourceId());
                    if((usedArtifactBytes>0||reservedArtifactBytes>0)
                            &&deletions.refundPdfArtifactBytes(job.owner(),usedArtifactBytes,reservedArtifactBytes)!=1)
                        throw new IllegalStateException("PDF_ARTIFACT_REFUND_FAILED");
                    // Foreign-key order, including the revision pointer and self-referencing retries.
                    deletions.links(job.sourceId());
                    deletions.clearActive(job.sourceId());
                    deletions.blocks(job.sourceId());
                    deletions.revisionsDelete(job.sourceId());
                    deletions.retryLinks(job.sourceId());
                    deletions.jobsDelete(job.sourceId());
                    deletions.admissions(job.sourceId());
                    deletions.versions(job.sourceId());
                    if (deletions.references(original.objectId()) == 0) {
                        // The usage lock serializes this decision with deduplicating imports.
                        deletions.markObject(original.objectId());
                        deletions.planOriginal(job.id(), original.objectId(), original.uploadId(), original.byteSize());
                    } else {
                        finish(job);
                    }
                });
            } else if ("original".equals(job.stage())) {
                // Network I/O never holds a business transaction; deleting an absent key is idempotent.
                storage.deleteCandidate(UUID.fromString(job.uploadId()));
                tx.executeWithoutResult(status -> {
                    cleanupLock(job);
                    if (deletions.fence(job.id(), token) == null) return;
                    if (deletions.deleteObject(job.objectId()) != 1
                            || deletions.refund(job.owner(), job.byteSize()) != 1) {
                        throw new IllegalStateException("DELETE_SETTLEMENT_FAILED");
                    }
                    // Existing candidate sweeper rechecks late PUTs for its seven-day window.
                    deletions.retireUpload(job.uploadId());
                    finish(job);
                });
            }
        } catch (RuntimeException failure) {
            // Store a classification only; SDK errors can contain private URLs or credentials.
            deletions.failed(job.id(), token);
        }
    }

    private void finish(Job job) {
        deletions.deleted(job.sourceId());
        deletions.succeeded(job.id());
    }

    private void ownerLock(String owner) {
        if (sources.lockActiveOwner(owner) == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
        sources.lockUsage(owner);
    }

    private void cleanupLock(Job job) {
        // Cleanup must also work after account disablement; it never returns private payloads.
        sources.lockUsage(job.owner());
        deletions.root(job.owner(), job.sourcePublicId());
    }

    private SourceDeletionMapper.Root activeRoot(String owner, String source) {
        var root = deletions.root(owner, source);
        if (root == null || !"active".equals(root.lifecycle())) throw missing();
        return root;
    }

    private String digest(String source, long epoch, List<String> dependencies) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                    (source + "\n" + epoch + "\n" + String.join("\n", dependencies)).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private Status view(Job job) {
        return new Status(job.publicId(), job.sourcePublicId(), job.state(), job.stage(),
                job.attempt(), job.failureCode(), job.requestedAt().toInstant(java.time.ZoneOffset.UTC),
                job.updatedAt().toInstant(java.time.ZoneOffset.UTC));
    }

    private BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND, "CONTENT_NOT_FOUND", "资料或删除任务不存在");
    }
}
