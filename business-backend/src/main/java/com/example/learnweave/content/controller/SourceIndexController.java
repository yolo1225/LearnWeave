package com.example.learnweave.content.controller;

import com.example.learnweave.common.*;
import com.example.learnweave.content.dto.*;
import com.example.learnweave.content.service.SourceIndexService;
import com.example.learnweave.platform.PlatformConfigService;
import com.example.learnweave.identity.dto.IdentityResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class SourceIndexController {
    private final SourceIndexService service;
    private final PlatformConfigService platformConfig;
    public SourceIndexController(SourceIndexService service, PlatformConfigService platformConfig){this.service=service;this.platformConfig=platformConfig;}
    private String owner(IdentityResponse user){if(user==null)throw new BusinessException(HttpStatus.UNAUTHORIZED,"AUTH_REQUIRED","请先登录");return user.userId();}
    private <T> ResponseEntity<ApiResponse<T>> response(HttpServletRequest request,T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success((String)request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME),body));}
    @PostMapping("/collections/{collection}/search")
    public ResponseEntity<ApiResponse<Map<String,Object>>> search(@AuthenticationPrincipal IdentityResponse user,@PathVariable UUID collection,
                @Valid @RequestBody SourceSearchRequest body,HttpServletRequest request){
        SourceRequestPolicy.requireQueryParameters(request);
        // 召回条数由管理员全局配置决定；忽略客户端覆盖值，避免页面间行为漂移。
        return response(request,service.search(owner(user),collection.toString(),body.query(),platformConfig.effective().topK()));
    }
    @GetMapping("/sources/{source}/versions/{version}/index-builds")
    public ResponseEntity<ApiResponse<SourceIndexStatus>> status(@AuthenticationPrincipal IdentityResponse user,@PathVariable UUID source,@PathVariable UUID version,HttpServletRequest request){
        SourceRequestPolicy.requireQueryParameters(request);return response(request,service.status(owner(user),source.toString(),version.toString()));
    }
    @GetMapping("/sources/{source}/versions/{version}/index-builds/{build}")
    public ResponseEntity<ApiResponse<SourceIndexStatus>> buildStatus(@AuthenticationPrincipal IdentityResponse user,@PathVariable UUID source,@PathVariable UUID version,
            @PathVariable UUID build,HttpServletRequest request){
        SourceRequestPolicy.requireQueryParameters(request);return response(request,service.buildStatus(owner(user),source.toString(),version.toString(),build.toString()));
    }
    @PostMapping("/sources/{source}/versions/{version}/index-builds")
    public ResponseEntity<ApiResponse<SourceIndexStatus>> rebuild(@AuthenticationPrincipal IdentityResponse user,@PathVariable UUID source,@PathVariable UUID version,
            @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody SourceRebuildRequest body,HttpServletRequest request){
        String owner=owner(user);SourceRequestPolicy.requireQueryParameters(request);
        if(!"admin".equals(user.role()))throw new BusinessException(HttpStatus.FORBIDDEN,"OPERATION_FORBIDDEN","重建是管理员维护操作");
        if(!Boolean.TRUE.equals(body.rebuild()))throw SourceRequestPolicy.invalidRequest();
        return response(request,service.rebuild(owner,source.toString(),version.toString(),body.parsingRevisionId().toString(),body.indexProfile(),key));
    }
    @PostMapping("/sources/{source}/versions/{version}/index-builds/{build}/retry")
    public ResponseEntity<ApiResponse<SourceIndexStatus>> retry(@AuthenticationPrincipal IdentityResponse user,@PathVariable UUID source,@PathVariable UUID version,
            @PathVariable UUID build,@RequestHeader("Idempotency-Key") String key,@RequestBody JsonNode body,HttpServletRequest request){
        SourceRequestPolicy.requireQueryParameters(request);SourceRequestPolicy.requireEmptyObject(body);
        return response(request,service.retry(owner(user),source.toString(),version.toString(),build.toString(),key));
    }
    @GetMapping("/sources/{source}/versions/{version}/parsing-revisions/{revision}/chunks/{chunk}")
    public ResponseEntity<ApiResponse<Map<String,Object>>> citation(@AuthenticationPrincipal IdentityResponse user,@PathVariable UUID source,@PathVariable UUID version,
            @PathVariable UUID revision,@PathVariable String chunk,@RequestParam UUID buildId,HttpServletRequest request){
        SourceRequestPolicy.requireQueryParameters(request,"buildId");
        if(!chunk.matches("[0-9a-f]{64}"))throw SourceRequestPolicy.invalidRequest();
        return response(request,service.citation(owner(user),source.toString(),version.toString(),revision.toString(),chunk,buildId.toString()));
    }
}
