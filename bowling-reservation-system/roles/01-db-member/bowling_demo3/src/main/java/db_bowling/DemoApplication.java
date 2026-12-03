package db_bowling;

import com.example.bowling.config.BusinessClockConfig;
import com.example.bowling.controller.LaneController;
import com.example.bowling.controller.UsageController;
import com.example.bowling.repository.LaneRepository;
import com.example.bowling.repository.UsageRepository;
import com.example.bowling.service.LaneService;
import com.example.bowling.service.UsageService;
import org.springframework.context.annotation.Import;
import org.springframework.boot.SpringApplication;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@Import({BusinessClockConfig.class, LaneController.class, UsageController.class,
        LaneRepository.class, UsageRepository.class, LaneService.class, UsageService.class})
@EnableScheduling
@SpringBootApplication
public class DemoApplication implements WebMvcConfigurer {
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/", "/members");
    }

    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }
}