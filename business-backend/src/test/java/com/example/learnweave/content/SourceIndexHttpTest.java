package com.example.learnweave.content;

import com.example.learnweave.common.ApiExceptionHandler;
import com.example.learnweave.content.controller.SourceIndexController;
import com.example.learnweave.content.service.SourceIndexService;
import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.platform.PlatformConfigService;
import org.junit.jupiter.api.*;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SourceIndexHttpTest {
    private final String id="11111111-1111-4111-8111-111111111111";
    private SourceIndexService service;
    private PlatformConfigService config;
    private MockMvc mvc;
    @BeforeEach void setup(){
        service=mock(SourceIndexService.class);
        config=mock(PlatformConfigService.class);
        when(config.effective()).thenReturn(new PlatformConfigService.Snapshot(1,false,50L*1024*1024,
                20L*1024*1024,"vlm",5,false));
        mvc=MockMvcBuilders.standaloneSetup(new SourceIndexController(service,config)).setControllerAdvice(new ApiExceptionHandler())
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().build())).build();
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    private void login(String role){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
        new IdentityResponse("trusted-owner","test","test",role,"active",id),null,List.of()));}
    @Test void unauthenticatedAndForgedOwnerRejected() throws Exception {
        mvc.perform(post("/api/v1/collections/"+id+"/search").contentType("application/json").content("{\"query\":\"JOIN\"}")).andExpect(status().isUnauthorized());
        login("user");
        mvc.perform(post("/api/v1/collections/"+id+"/search?owner=other").contentType("application/json").content("{\"query\":\"JOIN\"}")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
    @Test void searchUsesTrustedPrincipalAndNoStore() throws Exception {
        login("user");when(service.search("trusted-owner",id,"JOIN",5)).thenReturn(Map.of("results",List.of(),"notIndexedCount",0));
        mvc.perform(post("/api/v1/collections/"+id+"/search").contentType("application/json").content("{\"query\":\"JOIN\"}"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        verify(service).search("trusted-owner",id,"JOIN",5);
    }
    @Test void ordinaryUserCannotRebuildAndRetryBodyIsStrict() throws Exception {
        login("user");String path="/api/v1/sources/"+id+"/versions/"+id+"/index-builds";
        mvc.perform(post(path).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"parsingRevisionId\":\""+id+"\",\"indexProfile\":\"text-default-v1\",\"rebuild\":true}"))
            .andExpect(status().isForbidden());
        mvc.perform(post(path+"/"+id+"/retry").header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content("[]"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
