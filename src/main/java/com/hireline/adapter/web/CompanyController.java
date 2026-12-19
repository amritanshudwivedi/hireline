package com.hireline.adapter.web;

import java.util.List;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.hireline.app.InvalidInputException;
import com.hireline.app.company.CompanyContext;
import com.hireline.core.company.CompanyDoc;

/** The company documents (step 11): view, and replace one by pasting new text (a new version). */
@Controller
class CompanyController {

    private final CompanyContext company;

    CompanyController(CompanyContext company) {
        this.company = company;
    }

    @GetMapping("/company")
    String page(Model model) {
        return render(null, "", "", List.of(), model);
    }

    @PostMapping("/company/{kind}")
    String replace(@PathVariable CompanyDoc.Kind kind, @RequestParam(defaultValue = "") String title,
                   @RequestParam(defaultValue = "") String body, Model model) {
        try {
            company.replace(kind, title, body);
            return "redirect:/company#" + kind.sourceId();
        } catch (InvalidInputException e) {
            return render(kind, title, body, e.problems(), model);
        }
    }

    private String render(CompanyDoc.Kind editing, String title, String body, List<String> problems, Model model) {
        model.addAttribute("docs", company.current());
        model.addAttribute("editing", editing == null ? null : editing.name());
        model.addAttribute("title", title);
        model.addAttribute("body", body);
        model.addAttribute("problems", problems);
        model.addAttribute("maxTitle", CompanyDoc.MAX_TITLE);
        model.addAttribute("maxBody", CompanyDoc.MAX_BODY);
        return "company/view";
    }
}
