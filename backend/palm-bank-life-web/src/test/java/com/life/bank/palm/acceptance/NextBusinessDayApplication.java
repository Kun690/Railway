package com.life.bank.palm.acceptance;

import com.life.bank.palm.web.PalmBankLifeApplication;
import org.springframework.boot.SpringApplication;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;

/** Run a second report node on tomorrow's Beijing calendar without editing ledger facts. */
public class NextBusinessDayApplication {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(PalmBankLifeApplication.class);
        app.addInitializers(context -> context.getBeanFactory().registerSingleton("acceptanceReportClock",
                Clock.offset(Clock.system(ZoneId.of("Asia/Shanghai")), Duration.ofDays(1))));
        app.run(args);
    }
}
