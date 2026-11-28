package com.example.learnweave.content.service;

import java.time.Instant;
import java.util.List;

/** Removing a link never revokes the underlying source. Deletion does. */
public interface SourceDeletionService {
    record Impact(String sourceId, String impactVersion, List<String> collectionIds,
                  int processingJobs, int parsingRevisions, boolean sharedOriginal,
                  List<String> unavailableScopes) {}
    record Status(String deletionId, String sourceId, String state, String stage,
                  int attempt, String failureCode, Instant requestedAt, Instant updatedAt) {}
    void remove(String owner, String collection, String link);
    Impact preview(String owner, String source);
    Status confirm(String owner, String source, String impactVersion);
    Status status(String owner, String source, String deletion);
    Status retry(String owner, String source, String deletion);
    // Scheduler delegates to the same durable business operation after a restart.
    void cleanNext();
}
