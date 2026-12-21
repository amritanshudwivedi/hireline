package com.hireline.core.port;

import java.util.Optional;

import com.hireline.core.llm.ProviderChoice;

/** The saved in-app AI provider setting: at most one, replaced on save. */
public interface ProviderChoiceStore {

    Optional<ProviderChoice> find();

    void save(ProviderChoice choice);
}
