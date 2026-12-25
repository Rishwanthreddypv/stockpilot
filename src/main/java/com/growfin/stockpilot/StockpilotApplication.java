package com.growfin.stockpilot;

import com.growfin.stockpilot.alert.AlertSettings;
import com.growfin.stockpilot.job.WorkerSettings;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({WorkerSettings.class, AlertSettings.class})
public class StockpilotApplication {

	public static void main(String[] args) {
		SpringApplication.run(StockpilotApplication.class, args);
	}

}
