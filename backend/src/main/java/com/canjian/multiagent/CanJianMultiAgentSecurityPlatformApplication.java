package com.canjian.multiagent;

import com.canjian.multiagent.config.PlatformProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableConfigurationProperties(PlatformProperties.class)
@EnableAsync
@EnableScheduling
public class CanJianMultiAgentSecurityPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(CanJianMultiAgentSecurityPlatformApplication.class, args);
    }
}
