package com.aioptionstrading;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class OptionsTradingApplication {

    public static void main(String[] args) {
        SpringApplication.run(OptionsTradingApplication.class, args);
    }
}
