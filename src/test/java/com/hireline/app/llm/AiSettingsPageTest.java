package com.hireline.app.llm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.LinkedMultiValueMap;

import com.hireline.HireLineIntegrationTest;
import com.hireline.core.llm.ProviderChoice;
import com.hireline.core.llm.ProviderChoice.Slot;
import com.hireline.core.port.ProviderChoiceStore;

/** The Settings page and its table, with the fake AI: one provider, so nothing to choose (rule 9). */
@HireLineIntegrationTest
class AiSettingsPageTest {

    @Autowired TestRestTemplate http;
    @Autowired ProviderChoiceStore store;
    @Autowired AiProviders providers;
    @Autowired JdbcClient jdbc;

    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM ai_provider_setting").update();
    }

    @Test
    void withTheFakeAiThePageListsOneProviderAndOffersNothingToChoose() {
        String page = http.getForObject("/settings", String.class);

        assertThat(page).contains("data-testid=\"nav-settings\"").contains("Only one AI provider is set up")
                .contains("Not set up (set by LLM_FALLBACK_MODEL)").contains("data-testid=\"save-ai\" disabled");
    }

    @Test
    void choosingAProviderThatIsNotSetUpIsRefusedAndSavesNothing() {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("main", "LLM_FALLBACK");
        form.add("fallback", "NONE");
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        String page = http.postForObject("/settings/ai", new HttpEntity<>(form, headers), String.class);

        assertThat(page).contains("That provider is not set up");
        assertThat(store.find()).isEmpty();
    }

    @Test
    void theTableKeepsOneChoiceAndTheAppIgnoresOneThatNoLongerFits() {
        store.save(new ProviderChoice(Slot.LLM, null));
        store.save(new ProviderChoice(Slot.LLM_FALLBACK, Slot.LLM));

        assertThat(store.find()).contains(new ProviderChoice(Slot.LLM_FALLBACK, Slot.LLM));
        assertThat(providers.current()).isEqualTo(new ProviderChoice(Slot.LLM, null)); // only the fake AI is set up
    }
}
