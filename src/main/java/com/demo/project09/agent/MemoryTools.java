package com.demo.project09.agent;

import com.demo.project09.service.UserMemoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Long-term memory tools. The user id comes from the {@link ToolContext} (set by the server from the request),
 * never from the model, so a prompt cannot make the assistant read or change another user's memory.
 */
@Component
@RequiredArgsConstructor
public class MemoryTools {

    public static final String USER_ID = "userId";

    private final UserMemoryService memories;

    @Tool(description = "Remember a durable fact or preference the user told you that helps you assist with their "
            + "tasks (their name, a project they work on, how they like answers). Use it when the user asks you to "
            + "remember something.")
    public String rememberFact(@ToolParam(description = "The fact, as one short sentence") String fact,
                               ToolContext context) {
        String user = user(context);
        if (user == null) {
            return NO_USER;
        }
        try {
            return "Remembered: " + memories.add(user, fact).fact();
        } catch (IllegalArgumentException e) {
            return "Could not remember: " + e.getMessage();
        }
    }

    @Tool(description = "List everything remembered about the user, with ids")
    public Object listMemories(ToolContext context) {
        String user = user(context);
        return user == null ? NO_USER : memories.list(user);
    }

    @Tool(description = "Forget one remembered fact, by its id")
    public String forgetFact(@ToolParam(description = "The id of the remembered fact") Long id, ToolContext context) {
        String user = user(context);
        if (user == null) {
            return NO_USER;
        }
        return id != null && memories.delete(user, id) ? "Forgot fact " + id : "No remembered fact with id " + id;
    }

    private static final String NO_USER = "Memory is not available for this request";

    private static String user(ToolContext context) {
        Object u = context == null ? null : context.getContext().get(USER_ID);
        return u instanceof String s && !s.isBlank() ? s : null;
    }
}
