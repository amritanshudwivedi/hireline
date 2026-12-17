package com.hireline.app.candidate;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.InvalidInputException;
import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.FileStore;
import com.hireline.core.port.ResumeTextExtractor;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.port.UnreadableResumeException;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.resume.ContactDetails;

/**
 * Recruiter uploads resumes for a goal. Each readable file becomes a candidate at APPLIED,
 * then the AI reads it in the background. Unreadable files are reported, not fatal.
 */
@Service
public class UploadResumes {

    static final int MAX_FILES = 50;

    private final RoleProfileRepository profiles;
    private final ResumeTextExtractor textExtractor;
    private final FileStore fileStore;
    private final CandidateRepository candidates;
    private final StageEventRepository stageEvents;
    private final ExtractResumeFacts factExtractor;
    private final TransactionTemplate tx;

    public UploadResumes(RoleProfileRepository profiles, ResumeTextExtractor textExtractor, FileStore fileStore,
                         CandidateRepository candidates, StageEventRepository stageEvents,
                         ExtractResumeFacts factExtractor, TransactionTemplate tx) {
        this.profiles = profiles;
        this.textExtractor = textExtractor;
        this.fileStore = fileStore;
        this.candidates = candidates;
        this.stageEvents = stageEvents;
        this.factExtractor = factExtractor;
        this.tx = tx;
    }

    public record ResumeFile(String name, byte[] content) {
    }

    /** @param problems one line per file that was skipped */
    public record Result(int uploaded, List<String> problems) {
    }

    public Result upload(long goalId, List<ResumeFile> files) {
        // Design rule 3: nobody is judged against a bar a recruiter has not approved.
        RoleProfile profile = profiles.findLatestApproved(goalId).orElseThrow(() -> new InvalidInputException(
                "Approve the role profile before uploading resumes."));
        List<ResumeFile> chosen = files.stream().filter(f -> f.content().length > 0 || !f.name().isBlank()).toList();
        if (chosen.isEmpty()) {
            throw new InvalidInputException("Choose at least one resume file.");
        }
        if (chosen.size() > MAX_FILES) {
            throw new InvalidInputException("Upload at most " + MAX_FILES + " resumes at a time.");
        }
        List<String> criteria = profile.criteria().stream().map(Criterion::name).toList();

        List<String> problems = new ArrayList<>();
        int uploaded = 0;
        for (ResumeFile file : chosen) {
            String text;
            try {
                text = textExtractor.extract(file.content(), file.name());
            } catch (UnreadableResumeException e) {
                problems.add(e.getMessage());
                continue;
            }
            String storedFile = fileStore.save(file.content(), file.name());
            Candidate candidate = tx.execute(status -> {
                Candidate created = candidates.create(goalId, nameFromFile(file.name()),
                        ContactDetails.findEmail(text).orElse(null), storedFile, text);
                stageEvents.record(created.id(), null, Stage.APPLIED, Actor.RECRUITER, "Resume uploaded");
                return created;
            });
            factExtractor.extractInBackground(candidate.id(), criteria);
            uploaded++;
        }
        return new Result(uploaded, problems);
    }

    /** Placeholder until the AI reads the real name: "asha_verma-cv.pdf" → "asha verma cv". */
    static String nameFromFile(String fileName) {
        String base = fileName == null ? "" : fileName.replaceAll("\\.[A-Za-z0-9]{1,5}$", "");
        base = base.replaceAll("[_\\-.]+", " ").strip();
        return base.isEmpty() ? "Unnamed candidate" : base;
    }
}
