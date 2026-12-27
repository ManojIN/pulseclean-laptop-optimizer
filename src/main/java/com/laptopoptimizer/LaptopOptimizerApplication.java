package com.laptopoptimizer;

import com.laptopoptimizer.config.OptimizerProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(OptimizerProperties.class)
public class LaptopOptimizerApplication {

    public static void main(String[] args) {
        SpringApplication.run(LaptopOptimizerApplication.class, args);
    }
}
