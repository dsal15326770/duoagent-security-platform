package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.RequestDtos.PayloadReplayRequest;
import com.canjian.multiagent.service.PayloadReplayService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Run-owner scoped HTTP history and verified-finding payload repeater. */
@RestController
public class PayloadReplayController {

    private final PayloadReplayService replayService;

    public PayloadReplayController(PayloadReplayService replayService) {
        this.replayService = replayService;
    }

    @GetMapping("/api/payload-lab/history")
    public List<Map<String, Object>> history(@RequestParam(required = false) Long runId) {
        return replayService.history(runId);
    }

    @PostMapping("/api/runs/{runId}/payload-lab/replay")
    public Map<String, Object> replay(
            @PathVariable Long runId,
            @RequestBody PayloadReplayRequest request
    ) {
        return replayService.replay(runId, request);
    }
}
