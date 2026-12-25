package com.phonepro;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class PhoneProApplication {

    public static void main(String[] args) {
        SpringApplication.run(PhoneProApplication.class, args);
    }
}
