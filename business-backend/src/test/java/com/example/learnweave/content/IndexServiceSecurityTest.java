package com.example.learnweave.content;
import com.example.learnweave.content.config.*;
import com.example.learnweave.content.controller.IndexInputController;
import com.example.learnweave.content.controller.SourceProcessingInputController;
import com.example.learnweave.content.service.SourceIndexService;
import com.example.learnweave.content.service.SourceImportService;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IndexServiceSecurityTest {
    @Configuration @EnableWebSecurity @EnableWebMvc @Import(IndexServiceSecurity.class)
    static class TestConfig {
        @Bean IndexProperties properties(){var p=new IndexProperties();p.setEnabled(true);p.setServiceToken("s".repeat(40));return p;}
        @Bean SourceIndexService service(){return mock(SourceIndexService.class);}
        @Bean IndexInputController controller(SourceIndexService service){return new IndexInputController(service);}
        @Bean SourceImportService imports(){return mock(SourceImportService.class);}
        @Bean SourceProcessingInputController processingController(SourceImportService imports) {
            return new SourceProcessingInputController(imports);
        }
    }
    @Test void cookiesCannotReplaceServiceAuthentication() throws Exception {
        try(var context=new AnnotationConfigWebApplicationContext()){
            context.setServletContext(new MockServletContext());context.register(TestConfig.class);context.refresh();
            var service=context.getBean(SourceIndexService.class);String id=UUID.randomUUID().toString();
            when(service.input(id,1,"task-token")).thenReturn(Map.of("blocks",List.of()));
            var mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(FilterChainProxy.class)).build();
            String path="/internal/v1/index-inputs/"+id+"?attempt=1";
            mvc.perform(get(path).cookie(new jakarta.servlet.http.Cookie("access_token","browser-token"))).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization","Bearer bad")).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization","Bearer "+"s".repeat(40)).header("X-Task-Token","task-token"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
            verify(service,times(1)).input(id,1,"task-token");
        }
    }

    @Test void processingOriginalRequiresServiceIdentityAndTaskToken() throws Exception {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(TestConfig.class);
            context.refresh();
            var imports = context.getBean(SourceImportService.class);
            UUID job = UUID.randomUUID();
            UUID token = UUID.randomUUID();
            byte[] original = {65, 66};
            when(imports.readProcessingInput(job, 1, token)).thenReturn(original);
            var mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean(FilterChainProxy.class)).build();
            String path = "/internal/v1/source-processing-inputs/" + job + "?attempt=1";
            mvc.perform(get(path).header("X-Task-Token", token))
                    .andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", "Bearer " + "s".repeat(40)))
                    .andExpect(status().isBadRequest());
            mvc.perform(get(path).header("Authorization", "Bearer " + "s".repeat(40))
                            .header("X-Task-Token", token))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(content().bytes(original));
            verify(imports).readProcessingInput(job, 1, token);
        }
    }
}
