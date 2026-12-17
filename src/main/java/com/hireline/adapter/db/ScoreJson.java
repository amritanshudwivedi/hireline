package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.scoring.ResumeScore;

/** resume_score.breakdown is a jsonb array of ResumeScore.Line. Shared by the two repositories that read scores. */
final class ScoreJson {

    private static final TypeReference<List<ResumeScore.Line>> LINES = new TypeReference<>() {
    };

    private ScoreJson() {
    }

    static String breakdown(ObjectMapper json, ResumeScore score) {
        try {
            return json.writeValueAsString(score.lines());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize score breakdown", e);
        }
    }

    /** Reads score, must_haves_met and breakdown from the current row. */
    static ResumeScore read(ObjectMapper json, ResultSet rs) throws SQLException {
        try {
            return new ResumeScore(rs.getDouble("score"), rs.getBoolean("must_haves_met"),
                    json.readValue(rs.getString("breakdown"), LINES));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Bad breakdown JSON in resume_score", e);
        }
    }
}
