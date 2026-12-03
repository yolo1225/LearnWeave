package com.example.learnweave.content.service;
import com.example.learnweave.content.dto.SourceIndexStatus;
import java.util.Map;

public interface SourceIndexService {
    SourceIndexStatus status(String owner, String source, String version);
    SourceIndexStatus rebuild(String owner, String source, String version, String revision, String profile, String key);
    SourceIndexStatus buildStatus(String owner, String source, String version, String build);
    SourceIndexStatus retry(String owner, String source, String version, String build, String key);
    Map<String,Object> search(String owner, String collection, String query, int topK);
    Map<String,Object> citation(String owner, String source, String version, String revision, String chunk, String build);
    Map<String,Object> input(String build, int attempt, String token);
    void tick();
    void revoke(String source);
    boolean cleanSource(String source);
}
