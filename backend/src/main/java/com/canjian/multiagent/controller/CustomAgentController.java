package com.canjian.multiagent.controller;

import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.service.CustomAgentService;
import com.canjian.multiagent.service.CustomAgentService.Input;
import com.canjian.multiagent.service.CustomAgentService.View;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/custom-agents")
public class CustomAgentController {
    private final CustomAgentService agents;

    public CustomAgentController(CustomAgentService agents) { this.agents = agents; }

    @GetMapping
    public List<View> list() {
        AuthContext.requireUser();
        return agents.list();
    }

    @GetMapping("/{id}")
    public View get(@PathVariable Long id) {
        AuthContext.requireUser();
        return agents.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public View create(@RequestBody Input input) {
        AuthContext.requireAdmin();
        return agents.create(input);
    }

    @PutMapping("/{id}")
    public View update(@PathVariable Long id, @RequestBody Input input) {
        AuthContext.requireAdmin();
        return agents.update(id, input);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        AuthContext.requireAdmin();
        agents.delete(id);
    }
}
