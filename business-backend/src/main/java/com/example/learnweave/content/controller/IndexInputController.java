package com.example.learnweave.content.controller;
import com.example.learnweave.content.service.SourceIndexService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/** 只暴露任务限定输入，服务凭据由独立SecurityFilterChain校验。 */
@RestController
@RequestMapping("/internal/v1/index-inputs")
public class IndexInputController {
    private final SourceIndexService service;
    public IndexInputController(SourceIndexService service){this.service=service;}
    @GetMapping("/{build}")
    public ResponseEntity<Map<String,Object>> input(@PathVariable UUID build,@RequestParam int attempt,
            @RequestHeader("X-Task-Token") String token,HttpServletRequest request){
        SourceRequestPolicy.requireQueryParameters(request,"attempt");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.input(build.toString(),attempt,token));
    }
}
