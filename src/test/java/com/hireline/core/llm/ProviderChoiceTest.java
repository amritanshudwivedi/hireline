package com.hireline.core.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.hireline.core.llm.ProviderChoice.Slot;

class ProviderChoiceTest {

    private static final Set<Slot> BOTH = EnumSet.allOf(Slot.class);
    private static final Set<Slot> ONE = EnumSet.of(Slot.LLM);

    @Test
    void withNothingSavedTheOrderIsTheEnvironmentsAsBefore() {
        assertThat(ProviderChoice.effective(Optional.empty(), BOTH).order()).containsExactly(Slot.LLM, Slot.LLM_FALLBACK);
        assertThat(ProviderChoice.effective(Optional.empty(), ONE).order()).containsExactly(Slot.LLM);
    }

    @Test
    void aSavedChoiceSetsTheOrderOrDropsTheFallback() {
        var swapped = new ProviderChoice(Slot.LLM_FALLBACK, Slot.LLM);
        assertThat(ProviderChoice.effective(Optional.of(swapped), BOTH).order()).containsExactly(Slot.LLM_FALLBACK, Slot.LLM);
        var alone = new ProviderChoice(Slot.LLM_FALLBACK, null);
        assertThat(ProviderChoice.effective(Optional.of(alone), BOTH).order()).containsExactly(Slot.LLM_FALLBACK);
    }

    @Test
    void aSavedChoiceNamingAProviderNoLongerSetUpGivesWayToTheDefault() {
        var swapped = new ProviderChoice(Slot.LLM_FALLBACK, Slot.LLM);
        assertThat(ProviderChoice.effective(Optional.of(swapped), ONE).order()).containsExactly(Slot.LLM);
        var withFallback = new ProviderChoice(Slot.LLM, Slot.LLM_FALLBACK);
        assertThat(ProviderChoice.effective(Optional.of(withFallback), ONE).order()).containsExactly(Slot.LLM);
    }

    @Test
    void theFallbackIsNeverTheMainProviderAgain() {
        assertThatThrownBy(() -> new ProviderChoice(Slot.LLM, Slot.LLM)).isInstanceOf(IllegalArgumentException.class);
    }
}
