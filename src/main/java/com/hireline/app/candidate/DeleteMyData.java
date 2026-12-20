package com.hireline.app.candidate;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.hireline.core.candidate.Candidate;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.FileStore;
import com.hireline.core.port.ManagerRepository;

/**
 * The "delete my data" link in every email (design rule 11). Erasure means erasure: the candidate row
 * goes, and with it their facts, scores, emails and stage events; then the resume file.
 * Only the candidate id is logged.
 */
@Service
public class DeleteMyData {

    private static final Logger log = LoggerFactory.getLogger(DeleteMyData.class);

    private final CandidateRepository candidates;
    private final FileStore fileStore;
    private final ManagerRepository manager;

    public DeleteMyData(CandidateRepository candidates, FileStore fileStore, ManagerRepository manager) {
        this.manager = manager;
        this.candidates = candidates;
        this.fileStore = fileStore;
    }

    public Optional<Candidate> find(String token) {
        return token == null || token.isBlank() ? Optional.empty() : candidates.findByAccessToken(token);
    }

    /** @return false if there was nothing to delete (already deleted, or a wrong link) */
    public boolean delete(String token) {
        Optional<Candidate> candidate = find(token);
        if (candidate.isEmpty()) {
            return false;
        }
        candidates.delete(candidate.get().id());
        // Then the hiring manager's chat turns that showed or named them (decisions went with the row). After the
        // delete, so an answer finishing meanwhile finds the row gone and forgets them itself.
        manager.forget(candidate.get().id(), candidate.get().goalId(), candidate.get().name());
        fileStore.delete(candidate.get().resumeFile());
        log.info("Candidate {} deleted their data", candidate.get().id());
        return true;
    }
}
