package com.hireline;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync // background AI work (design rule 5)
public class HireLineApplication {

    public static void main(String[] args) {
        SpringApplication.run(HireLineApplication.class, args);
    }
}
