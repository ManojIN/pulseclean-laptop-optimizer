package com.laptopoptimizer.controller;

import com.laptopoptimizer.config.OptimizerProperties;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class DashboardViewController {

    private final OptimizerProperties properties;

    public DashboardViewController(OptimizerProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/")
    public String dashboard(Model model) {
        model.addAttribute("portalMode", properties.isPortalMode());
        return "index";
    }
}
