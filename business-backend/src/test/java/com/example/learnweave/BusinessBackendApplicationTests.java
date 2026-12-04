package com.example.learnweave;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import static org.assertj.core.api.Assertions.assertThat;
import org.springframework.boot.test.context.SpringBootTest;

/** Infrastructure-backed startup smoke; CI supplies isolated configuration. */
@EnabledIfEnvironmentVariable(named = "LW_STARTUP_SMOKE", matches = "true")
@SpringBootTest
class BusinessBackendApplicationTests {

	@Autowired ApplicationContext context;

	@Test
	void contextLoads() {
        assertThat(context.getBean(javax.sql.DataSource.class)).isNotNull();
        assertThat(context.getBean("sourceOssClient")).isNotNull();
        assertThat(context.getBean("m2DownloadExecutor")).isNotNull();
	}

}
