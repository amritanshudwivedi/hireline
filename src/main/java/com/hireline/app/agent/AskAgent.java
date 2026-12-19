package com.hireline.app.agent;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.app.pipeline.PipelineForecast;
import com.hireline.core.agent.AgentRun;
import com.hireline.core.port.AgentRepository;

/** The recruiter asks the agent to look at a goal: one run at a time per goal, in the background. */
@Service
public class AskAgent {

    private final AgentRepository agent;
    private final PipelineForecast pipeline;
    private final PipelineAgent pipelineAgent;

    public AskAgent(AgentRepository agent, PipelineForecast pipeline, PipelineAgent pipelineAgent) {
        this.agent = agent;
        this.pipeline = pipeline;
        this.pipelineAgent = pipelineAgent;
    }

    public AgentRun ask(long goalId) {
        if (pipeline.forecast(goalId).isEmpty()) {
            throw new InvalidInputException("Approve the role profile first: the agent needs a forecast to look at.");
        }
        AgentRun run = agent.startRun(goalId)
                .orElseThrow(() -> new InvalidInputException("The agent is already looking at this goal."));
        pipelineAgent.runInBackground(run.id());
        return run;
    }
}
