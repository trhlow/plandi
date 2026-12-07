package com.plandi;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class PlandiApplication {

    public static void main(String[] args) {
        SpringApplication.run(PlandiApplication.class, args);
    }

    // Code phụ thuộc thời gian lấy giờ qua bean này để test tua được thời gian (ví dụ link mời hết hạn).
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
