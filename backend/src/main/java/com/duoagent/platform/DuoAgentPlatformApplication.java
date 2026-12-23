package com.duoagent.platform;

import com.duoagent.platform.config.PlatformProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableConfigurationProperties(PlatformProperties.class)
@EnableAsync
@EnableScheduling
public class DuoAgentPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(DuoAgentPlatformApplication.class, args);
    }
}
