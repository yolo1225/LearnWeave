package com.example.learnweave.content.service.impl;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.config.IndexProperties;
import com.example.learnweave.content.dto.SourceIndexStatus;
import com.example.learnweave.content.entity.SourceIndexBuild;
import com.example.learnweave.content.mapper.SourceIndexMapper;
import com.example.learnweave.content.mapper.SourceMapper;
import com.example.learnweave.content.service.SourceIndexService;
import com.example.learnweave.content.storage.IndexExecutorClient;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Service
public class SourceIndexServiceImpl implements SourceIndexService {
    private final SourceIndexMapper mapper;
    private final SourceMapper sources;
    private final IndexExecutorClient executor;
    private final IndexProperties config;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    public SourceIndexServiceImpl(SourceIndexMapper mapper,SourceMapper sources,IndexExecutorClient executor,
                                  IndexProperties config,ObjectMapper json,PlatformTransactionManager manager) {
        this.mapper=mapper;this.sources=sources;this.executor=executor;this.config=config;this.json=json;
        this.tx=new TransactionTemplate(manager);
    }
    private BusinessException missing() { return new BusinessException(HttpStatus.NOT_FOUND,"CONTENT_NOT_FOUND","资料不存在或不可访问"); }
    private BusinessException conflict() { return new BusinessException(HttpStatus.CONFLICT,"SEARCH_SCOPE_CHANGED","资料或索引已变化，请重试"); }
    private Map<String,Object> active(String owner,String source,String version) {
        var row=mapper.active(owner,source,version);if(row==null)throw missing();return row;
    }
    private String str(Map<String,Object> row,String key) { return Objects.toString(row.get(key),""); }
    private long epoch(Map<String,Object> row) { return ((Number)row.get("epoch")).longValue(); }
    public static String sha(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch(Exception e) { throw new IllegalStateException(e); }
    }
    private Object sorted(JsonNode node) {
        if(node.isObject()) { var m=new TreeMap<String,Object>();node.properties().forEach(e->m.put(e.getKey(),sorted(e.getValue())));return m; }
        if(node.isArray()) { var list=new ArrayList<Object>();node.forEach(v->list.add(sorted(v)));return list; }
        if(node.isNull()) return null;
        if(node.isBoolean()) return node.booleanValue();
        if(node.isIntegralNumber()) return node.longValue();
        return node.asText();
    }
    private SourceIndexStatus view(SourceIndexBuild b) {
        return new SourceIndexStatus(b.getPublicId(),b.getState(),b.getRevisionId(),b.getChunkCount(),b.getFailureCode(),"failed".equals(b.getState()));
    }
    @Override public SourceIndexStatus status(String owner,String source,String version) {
        var row=active(owner,source,version);var b=mapper.latest(version);
        if(b==null || !b.getRevisionId().equals(str(row,"revision_id"))) {
            String reason=config.isEnabled()?mapper.blockedReason(str(row,"revision_id")):"INDEX_SERVICE_NOT_CONFIGURED";
            return new SourceIndexStatus(null,reason==null?"queued":"blocked",str(row,"revision_id"),0,reason,false);
        }
        if("failed".equals(b.getState())&&"BUDGET_EXCEEDED".equals(mapper.blockedReason(b.getRevisionId())))
            return new SourceIndexStatus(b.getPublicId(),"blocked",b.getRevisionId(),b.getChunkCount(),"BUDGET_EXCEEDED",false);
        return view(b);
    }
    private SourceIndexBuild enqueue(Map<String,Object> row,String profile,String retryOf,boolean force) {
        var old=mapper.latest(str(row,"version_id"));
        if(old!=null && ("queued".equals(old.getState())||"building".equals(old.getState()))) {
            boolean sameRevision = old.getRevisionId().equals(str(row,"revision_id"));
            if (sameRevision && old.getProfile().equals(profile)) return old;
            mapper.fail(old.getPublicId(), sameRevision ? "PROFILE_CHANGED" : "PARSING_REVISION_CHANGED");
        }
        if(!force && retryOf==null && old!=null && old.getRevisionId().equals(str(row,"revision_id")) && old.getProfile().equals(profile)
                && "ready".equals(old.getState()))return old;
        if(mapper.activeCount()>=10)throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS,"INDEX_QUEUE_FULL","搜索处理队列已满");
        var b=new SourceIndexBuild();b.setPublicId(UUID.randomUUID().toString());
        b.setSourceId(str(row,"source_id"));b.setVersionId(str(row,"version_id"));b.setRevisionId(str(row,"revision_id"));
        b.setOwner(str(row,"owner"));b.setEpoch(epoch(row));b.setProfile(profile);b.setGeneration(old==null?1:old.getGeneration()+1);
        b.setAttempt(1);b.setLeaseToken(UUID.randomUUID().toString());b.setRetryOf(retryOf);
        b.setInputHash(sha(b.getSourceId()+":"+b.getRevisionId()+":"+b.getEpoch()+":"+profile));
        mapper.insert(b);return mapper.build(b.getPublicId());
    }
    @Override public SourceIndexStatus retry(String owner,String source,String version,String build,String key) {
        if(key==null||!key.matches("[!-~]{16,128}")) throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","需要有效幂等键");
        var caps=executor.call("GET","/internal/v1/capabilities",null);
        if(!caps.path("blockedReason").isNull())throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,"EMBEDDING_NOT_CONFIGURED","向量服务配置尚未完成");
        return tx.execute(t->{
            sources.lockActiveOwner(owner); mapper.lockQueue(); mapper.lockSource(source);var row=active(owner,source,version);
            String hash=sha(source+":"+version+":"+build);String old=mapper.commandHash(owner,key);
            if(old!=null){if(!old.equals(hash))throw conflict();return view(mapper.build(mapper.commandBuild(owner,key)));}
            var b=mapper.build(build);
            if(b==null||!b.getOwner().equals(owner)||!b.getVersionId().equals(version)||!b.getSourceId().equals(source))throw missing();
            if(!"failed".equals(b.getState())||!b.getRevisionId().equals(str(row,"revision_id")))throw conflict();
            var next=enqueue(row,caps.path("profile").asText(),build,false);
            mapper.command(owner,key,hash,next.getPublicId());return view(next);
        });
    }
    @Override public SourceIndexStatus buildStatus(String owner,String source,String version,String build) {
        active(owner,source,version);var row=mapper.build(build);
        if(row==null||!owner.equals(row.getOwner())||!source.equals(row.getSourceId())||!version.equals(row.getVersionId()))throw missing();
        return view(row);
    }
    @Override public SourceIndexStatus rebuild(String owner,String source,String version,String revision,String profile,String key) {
        if(!"text-default-v1".equals(profile)||key==null||!key.matches("[!-~]{16,128}"))throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","重建参数无效");
        var caps=executor.call("GET","/internal/v1/capabilities",null);
        if(!caps.path("blockedReason").isNull())throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,"EMBEDDING_NOT_CONFIGURED","向量服务配置尚未完成");
        return tx.execute(t->{
            if(sources.lockActiveOwner(owner)==null)throw missing();mapper.lockQueue();mapper.lockSource(source);var row=active(owner,source,version);
            if(!revision.equals(str(row,"revision_id")))throw conflict();
            String hash=sha("rebuild:"+source+":"+revision+":"+profile),old=mapper.commandHash(owner,key);
            if(old!=null){if(!old.equals(hash))throw conflict();return view(mapper.build(mapper.commandBuild(owner,key)));}
            var next=enqueue(row,caps.path("profile").asText(),null,true);
            mapper.command(owner,key,hash,next.getPublicId());return view(next);
        });
    }
    @Override public Map<String,Object> input(String id,int attempt,String token) {
        var b=mapper.build(id);
        if(b==null||attempt!=b.getAttempt()||token==null||!MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),b.getLeaseToken().getBytes(StandardCharsets.UTF_8)))throw missing();
        if(!Set.of("queued","building").contains(b.getState())||b.getLeaseUntil().isBefore(LocalDateTime.now(ZoneOffset.UTC))
                ||b.getDeadline().isBefore(LocalDateTime.now(ZoneOffset.UTC)))throw conflict();
        var row=active(b.getOwner(),b.getSourceId(),b.getVersionId());
        if(epoch(row)!=b.getEpoch()||!str(row,"revision_id").equals(b.getRevisionId()))throw missing();
        var blocks=new ArrayList<Map<String,Object>>();
        for(var rowBlock:mapper.blocks(b.getRevisionId())) {
            var block=new LinkedHashMap<String,Object>();
            block.put("blockId",rowBlock.get("block_id"));block.put("startCodePoint",rowBlock.get("start_code_point"));
            block.put("endCodePoint",rowBlock.get("end_code_point"));block.put("text",rowBlock.get("body"));
            block.put("kind",Objects.toString(rowBlock.get("kind"),"text"));
            JsonNode locator=json.readTree(Objects.toString(rowBlock.get("locator_json"),"{}"));
            if(locator.path("pageNumber").asInt(0)>0)block.put("pageNumber",locator.path("pageNumber").asInt());
            blocks.add(block);
        }
        return Map.of("inputHash",b.getInputHash(),"profile",b.getProfile(),"owner",b.getOwner(),"format",str(row,"format"),
                "parsingRevisionId",b.getRevisionId(),"blocks",blocks);
    }
    @Override public void tick() {
        if(!config.isEnabled())return;
        mapper.discover();
        JsonNode caps;
        try { caps=executor.call("GET","/internal/v1/capabilities",null); }
        catch(BusinessException e){for(var row:mapper.due())mapper.blocked(str(row,"revision_id"),e.getCode());return;}
        for(var due:mapper.due()) {
            if(!caps.path("blockedReason").isNull()){mapper.blocked(str(due,"revision_id"),caps.path("blockedReason").asText());continue;}
            tx.executeWithoutResult(t->{
                mapper.lockQueue();mapper.lockSource(str(due,"source_id"));
                var row=mapper.active(str(due,"owner"),str(due,"source_id"),str(due,"version_id"));
                if(row==null||!str(row,"revision_id").equals(str(due,"revision_id")))return;
                if(mapper.activeCount()>=10){mapper.blocked(str(row,"revision_id"),"INDEX_QUEUE_FULL");return;}
                enqueue(row,caps.path("profile").asText(),null,false);mapper.fulfilled(str(row,"revision_id"));
            });
        }
        for(var b:mapper.pending()) {
            if(mapper.heartbeat(b.getPublicId())==0){mapper.fail(b.getPublicId(),"INDEX_TIMEOUT");continue;}
            try {
                active(b.getOwner(),b.getSourceId(),b.getVersionId());
                if(b.getTaskId()==null) {
                    var result=executor.call("POST","/internal/v1/index-tasks",Map.of("schemaVersion","source-index-1","buildId",b.getPublicId(),"attempt",b.getAttempt(),
                            "inputHash",b.getInputHash(),"profile",b.getProfile(),"leaseToken",b.getLeaseToken()));
                    mapper.submitted(b.getPublicId(),result.path("taskId").asText());
                } else {
                    var result=executor.call("GET","/internal/v1/index-tasks/"+b.getTaskId(),null);
                    if("succeeded".equals(result.path("state").asText()))publish(b,executor.call("GET","/internal/v1/index-tasks/"+b.getTaskId()+"/result",null));
                    else if(Set.of("failed","cancelled").contains(result.path("state").asText())) {
                        String code=result.path("failureCode").asText("INDEX_FAILED");
                        mapper.fail(b.getPublicId(),code);
                        if("BUDGET_EXCEEDED".equals(code))mapper.deferBudget(b.getRevisionId());
                    }
                }
            } catch(BusinessException error) {
                if(error.getStatus()==HttpStatus.NOT_FOUND) mapper.fail(b.getPublicId(),"SOURCE_REVOKED");
                else if(error.getStatus()==HttpStatus.BAD_REQUEST||error.getStatus()==HttpStatus.UNPROCESSABLE_ENTITY)
                    mapper.fail(b.getPublicId(),error.getCode());
            }
              catch(RuntimeException error) { mapper.fail(b.getPublicId(),"INVALID_INDEX_RESULT"); }
        }
        for(var b:mapper.obsolete()) if(!b.getPublicId().equals(mapper.headId(b.getVersionId())))clean(b);
    }
    private void publish(SourceIndexBuild b,JsonNode result) {
        if(!"source-index-1".equals(result.path("schemaVersion").asText())||!b.getProfile().equals(result.path("profile").asText()))throw conflict();
        var chunks=result.path("chunks");
        if(!chunks.isArray()||chunks.size()>10000)throw conflict();
        String manifest=json.writeValueAsString(sorted(chunks));
        if(!sha(manifest).equals(result.path("manifestHash").asText()))throw conflict();
        var originalBlocks=mapper.blocks(b.getRevisionId());
        String text=String.join("",originalBlocks.stream().map(r->str(r,"body")).toList());
        int length=text.codePointCount(0,text.length()),children=0;var ids=new HashSet<String>();
        var byId=new HashMap<String,JsonNode>();
        for(var c:chunks) {
            int start=c.path("startCodePoint").asInt(-1),end=c.path("endCodePoint").asInt(-1);
            String kind=c.path("kind").asText(),id=c.path("chunkId").asText();
            if(!Set.of("parent","child").contains(kind)||start<0||end<=start||end>length||!ids.add(id)
                    ||!sha(slice(text,start,end)).equals(c.path("textSha256").asText())
                    ||!sha(json.writeValueAsString(List.of(b.getRevisionId(),kind,start,end,b.getProfile()))).equals(id))throw conflict();
            if(slice(text,start,end).getBytes(StandardCharsets.UTF_8).length>("child".equals(kind)?768:2048))throw conflict();
            var spans=c.path("blockSpans");int index=0;
            if(!spans.isArray())throw conflict();
            for(var block:originalBlocks){
                int blockStart=((Number)block.get("start_code_point")).intValue(),blockEnd=((Number)block.get("end_code_point")).intValue();
                if(blockStart<end&&blockEnd>start){
                    if(index>=spans.size())throw conflict();var span=spans.get(index++);
                    if(!str(block,"block_id").equals(span.path("blockId").asText())
                        ||span.path("localStart").asInt(-1)!=Math.max(start,blockStart)-blockStart
                        ||span.path("localEnd").asInt(-1)!=Math.min(end,blockEnd)-blockStart)throw conflict();
                    int page=json.readTree(Objects.toString(block.get("locator_json"),"{}")).path("pageNumber").asInt(0);
                    if(page>0&&span.path("pageNumber").asInt(-1)!=page)throw conflict();
                }
            }
            if(index!=spans.size()||!c.path("sectionPath").isArray()||!c.path("boundaryTruncated").isBoolean())throw conflict();
            byId.put(id,c);if("child".equals(kind))children++;
        }
        for(var c:chunks)if("child".equals(c.path("kind").asText())){
            var parent=byId.get(c.path("parentId").asText());
            if(parent==null||!"parent".equals(parent.path("kind").asText())
                ||parent.path("startCodePoint").asInt()>c.path("startCodePoint").asInt()
                ||parent.path("endCodePoint").asInt()<c.path("endCodePoint").asInt()
                ||!parent.path("sectionPath").equals(c.path("sectionPath")))throw conflict();
        }
        if(children<1||children>5000||children!=result.path("chunkCount").asInt())throw conflict();
        final int count=children;
        tx.executeWithoutResult(t->{
            mapper.lockSource(b.getSourceId());var row=active(b.getOwner(),b.getSourceId(),b.getVersionId());
            var latest=mapper.latest(b.getVersionId());
            if(epoch(row)!=b.getEpoch()||!b.getRevisionId().equals(str(row,"revision_id"))||!latest.getPublicId().equals(b.getPublicId()))throw conflict();
            if(mapper.ready(b.getPublicId(),manifest,result.path("manifestHash").asText(),count)!=1)throw conflict();
            mapper.head(b.getVersionId(),b.getPublicId());
        });
    }
    public static String slice(String text,int start,int end) {
        return text.substring(text.offsetByCodePoints(0,start),text.offsetByCodePoints(0,end));
    }
    private String fingerprint(List<SourceIndexBuild> scope) {
        return sha(scope.stream().map(b->b.getPublicId()+":"+b.getEpoch()).reduce("",(a,b)->a+";"+b));
    }
    @Override public Map<String,Object> search(String owner,String collection,String query,int topK) {
        if(query==null||query.isBlank()||query.codePointCount(0,query.length())>1000||topK<1||topK>20)throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","查询应为1至1000个字符");
        var scope=tx.execute(t->{if(mapper.lockCollection(owner,collection)==null)throw missing();return mapper.scope(owner,collection);});
        if(scope.size()>100)throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"SEARCH_SCOPE_TOO_LARGE","请缩小资料范围");
        if(scope.isEmpty())return Map.of("results",List.of(),"notIndexedCount",mapper.sourceCount(owner,collection),"scopeDigest",fingerprint(scope));
        if(scope.stream().map(SourceIndexBuild::getProfile).distinct().count()!=1)throw conflict();
        String before=fingerprint(scope);
        String membersBefore=sha(String.join(";",mapper.members(owner,collection)));
        var result=executor.call("POST","/internal/v1/retrievals",Map.of("owner",owner,"query",query,"topK",topK,"profile",scope.getFirst().getProfile(),
                "scopes",scope.stream().map(b->Map.of("buildId",b.getPublicId(),"attempt",b.getAttempt())).toList()));
        var hits=new ArrayList<Map<String,Object>>();var parents=new HashSet<String>();int remainingContext=8192;
        for(var hit:result.path("results")) {
            var build=scope.stream().filter(b->b.getPublicId().equals(hit.path("buildId").asText())).findFirst().orElseThrow(this::conflict);
            var citation=citation(owner,build.getSourceId(),build.getVersionId(),build.getRevisionId(),hit.path("chunkId").asText(),build.getPublicId());
            if(parents.add(build.getPublicId()+citation.get("parentId"))) {
                var item=new LinkedHashMap<>(citation);
                int size=item.get("text").toString().getBytes(StandardCharsets.UTF_8).length;
                if(size>remainingContext){
                    size=item.get("snippet").toString().getBytes(StandardCharsets.UTF_8).length;
                    if(size>remainingContext)continue;
                    item.put("text",item.get("snippet"));item.put("contextLocator",item.get("exactMatchLocator"));item.put("contextTruncated",true);
                }
                remainingContext-=size;item.put("distance",hit.path("distance").asDouble());hits.add(item);
            }
        }
        return tx.execute(t->{
            if(mapper.lockCollection(owner,collection)==null)throw missing();
            for(var b:scope)mapper.lockSource(b.getSourceId());
            if(!before.equals(fingerprint(mapper.scope(owner,collection)))||!membersBefore.equals(sha(String.join(";",mapper.members(owner,collection)))))throw conflict();
            return Map.of("results",hits,"scopeDigest",before,"notIndexedCount",Math.max(0,mapper.sourceCount(owner,collection)-scope.size()));
        });
    }
    @Override public Map<String,Object> citation(String owner,String source,String version,String revision,String chunk,String buildId) {
        var current=active(owner,source,version);var b=mapper.build(buildId);
        if(b==null||!b.getOwner().equals(owner)||!b.getSourceId().equals(source)||!b.getVersionId().equals(version)||!b.getRevisionId().equals(revision))throw missing();
        if(b.isCleaned())throw new BusinessException(HttpStatus.GONE,"CITATION_EXPIRED","历史引用已清理");
        if(!"ready".equals(b.getState())||b.getManifest()==null)throw missing();
        var manifest=json.readTree(b.getManifest());JsonNode match=null,parent=null;
        for(var c:manifest)if(c.path("chunkId").asText().equals(chunk)&&"child".equals(c.path("kind").asText()))match=c;
        if(match==null)throw missing();
        for(var c:manifest)if(c.path("chunkId").asText().equals(match.path("parentId").asText()))parent=c;
        if(parent==null)throw conflict();
        String text=String.join("",mapper.blocks(revision).stream().map(r->str(r,"body")).toList());
        int start=match.path("startCodePoint").asInt(),end=match.path("endCodePoint").asInt();
        int contextStart=parent.path("startCodePoint").asInt(),contextEnd=parent.path("endCodePoint").asInt();
        // 父级较短或命中超长单元时，按需补同节左右各一个完整子单元，不重复向量化。
        if(match.path("boundaryTruncated").asBoolean()||slice(text,contextStart,contextEnd).getBytes(StandardCharsets.UTF_8).length<1024) {
            JsonNode left=null,right=null;
            for(var c:manifest)if("child".equals(c.path("kind").asText())&&c.path("sectionPath").equals(match.path("sectionPath"))) {
                if(c.path("endCodePoint").asInt()<=contextStart&&(left==null||c.path("endCodePoint").asInt()>left.path("endCodePoint").asInt()))left=c;
                if(c.path("startCodePoint").asInt()>=contextEnd&&(right==null||c.path("startCodePoint").asInt()<right.path("startCodePoint").asInt()))right=c;
            }
            if(left!=null&&slice(text,left.path("startCodePoint").asInt(),contextEnd).getBytes(StandardCharsets.UTF_8).length<=2048)contextStart=left.path("startCodePoint").asInt();
            if(right!=null&&slice(text,contextStart,right.path("endCodePoint").asInt()).getBytes(StandardCharsets.UTF_8).length<=2048)contextEnd=right.path("endCodePoint").asInt();
        }
        var response=new LinkedHashMap<String,Object>();
        response.put("sourceId",source);response.put("sourceVersionId",version);response.put("parsingRevisionId",revision);
        response.put("buildId",buildId);response.put("chunkId",chunk);response.put("parentId",match.path("parentId").asText());
        response.put("title",current.get("title"));response.put("snippet",slice(text,start,end));response.put("text",slice(text,contextStart,contextEnd));
        response.put("exactMatchLocator",Map.of("kind","textRange","startCodePoint",start,"endCodePoint",end));
        response.put("contextLocator",Map.of("kind","textRange","startCodePoint",contextStart,"endCodePoint",contextEnd));
        var physicalPages=new java.util.TreeSet<Integer>();
        for(var span:match.path("blockSpans"))if(span.path("pageNumber").asInt(0)>0)physicalPages.add(span.path("pageNumber").asInt());
        if(!physicalPages.isEmpty())response.put("physicalPages",List.copyOf(physicalPages));
        response.put("contextTruncated",match.path("boundaryTruncated").asBoolean());
        response.put("isCurrent",revision.equals(str(current,"revision_id"))&&buildId.equals(mapper.headId(version)));
        return tx.execute(t->{mapper.lockSource(source);var row=active(owner,source,version);if(epoch(row)!=b.getEpoch())throw missing();return response;});
    }
    @Override public void revoke(String source) { mapper.removeHeads(source);mapper.revoke(source); }
    private boolean clean(SourceIndexBuild b) {
        try {
            if(b.getCleanupId()==null){var result=executor.call("POST","/internal/v1/index-cleanups",Map.of("buildId",b.getPublicId()));mapper.cleanup(b.getPublicId(),result.path("cleanupId").asText());return false;}
            var result=executor.call("GET","/internal/v1/index-cleanups/"+b.getCleanupId(),null);
            if("succeeded".equals(result.path("state").asText())){mapper.cleaned(b.getPublicId());return true;}
        } catch(BusinessException error) { /* 持久步骤下次继续；不能提前释放删除状态。 */ }
        return false;
    }
    @Override public boolean cleanSource(String source) {
        boolean done=true;for(var b:mapper.forSource(source))if(!clean(b))done=false;return done;
    }
}
