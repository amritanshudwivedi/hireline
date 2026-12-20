package com.hireline.adapter.web;

import com.hireline.app.usage.UsageReport;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** The AI usage page (sidebar): tokens and cost of every AI call, and what the cache saved. */
@Controller
class UsageController {

    private final UsageReport report;

    UsageController(UsageReport report) {
        this.report = report;
    }

    @GetMapping("/usage")
    String page(Model model) {
        model.addAttribute("report", report.report());
        return "usage/view";
    }
}
