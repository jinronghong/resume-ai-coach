package com.resumecoach;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class ResumeCoachApplication {

    public static void main(String[] args) {
        SpringApplication.run(ResumeCoachApplication.class, args);
    }
}
