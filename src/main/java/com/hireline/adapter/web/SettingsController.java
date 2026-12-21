package com.hireline.adapter.web;

import java.util.List;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.hireline.app.InvalidInputException;
import com.hireline.app.llm.AiProviders;
import com.hireline.core.llm.ProviderChoice.Slot;

/** Settings: which configured AI provider answers first, and the fallback. Applies from the next AI call. */
@Controller
class SettingsController {

    private final AiProviders providers;

    SettingsController(AiProviders providers) {
        this.providers = providers;
    }

    /** One configured (or not) provider, as the page lists it. */
    record Option(Slot slot, String label, boolean configured) {
    }

    @GetMapping("/settings")
    String page(Model model) {
        return render(List.of(), model);
    }

    /** fallback "NONE" = no fallback. */
    @PostMapping("/settings/ai")
    String chooseAi(@RequestParam Slot main, @RequestParam(defaultValue = "NONE") String fallback, Model model,
                    RedirectAttributes redirect) {
        try {
            providers.choose(main, "NONE".equals(fallback) ? null : Slot.valueOf(fallback));
            redirect.addFlashAttribute("saved", true);
            return "redirect:/settings";
        } catch (InvalidInputException | IllegalArgumentException e) {
            return render(e instanceof InvalidInputException i ? i.problems() : List.of("Unknown provider."), model);
        }
    }

    private String render(List<String> problems, Model model) {
        List<Option> options = List.of(option(Slot.LLM, "set by LLM_MODEL"),
                option(Slot.LLM_FALLBACK, "set by LLM_FALLBACK_MODEL"));
        model.addAttribute("options", options);
        model.addAttribute("current", providers.current());
        model.addAttribute("twoProviders", providers.configured().size() > 1);
        model.addAttribute("problems", problems);
        return "settings/view";
    }

    private Option option(Slot slot, String source) {
        return providers.model(slot)
                .map(model -> new Option(slot, model + " (" + source + ")", true))
                .orElseGet(() -> new Option(slot, "Not set up (" + source + ")", false));
    }
}
