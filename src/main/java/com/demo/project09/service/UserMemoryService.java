package com.demo.project09.service;

import com.demo.project09.dto.MemoryItem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Long-term memory: short facts remembered per user, across conversations. Conversation history lives in the
 * Spring AI session store; this is the part that outlives a conversation.
 */
@Service
public class UserMemoryService {

    static final int MAX_FACT_LENGTH = 200; // user_memory.fact is VARCHAR(200)

    private final JdbcTemplate jdbc;
    private final int maxFactsPerUser;

    public UserMemoryService(JdbcTemplate jdbc, @Value("${todo.memory.max-facts-per-user:20}") int maxFactsPerUser) {
        this.jdbc = jdbc;
        this.maxFactsPerUser = maxFactsPerUser;
    }

    public List<MemoryItem> list(String userId) {
        return jdbc.query("SELECT id, fact, created_at FROM user_memory WHERE user_id=? ORDER BY id",
                (rs, i) -> new MemoryItem(rs.getLong("id"), rs.getString("fact"),
                        rs.getTimestamp("created_at").toInstant().toString()), userId);
    }

    /**
     * Remember a fact. Returns the existing entry when the same fact is already stored.
     *
     * @throws IllegalArgumentException when the fact is blank/too long or the user's memory is full
     */
    public MemoryItem add(String userId, String fact) {
        if (fact == null || fact.isBlank()) {
            throw new IllegalArgumentException("The fact must not be blank");
        }
        String f = fact.trim();
        if (f.length() > MAX_FACT_LENGTH) {
            throw new IllegalArgumentException("The fact is too long (max " + MAX_FACT_LENGTH + " characters)");
        }
        List<MemoryItem> existing = list(userId);
        Optional<MemoryItem> same = existing.stream().filter(m -> m.fact().equalsIgnoreCase(f)).findFirst();
        if (same.isPresent()) {
            return same.get();
        }
        if (existing.size() >= maxFactsPerUser) {
            throw new IllegalArgumentException(
                    "Memory is full (" + maxFactsPerUser + " facts). Forget something first.");
        }
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement("INSERT INTO user_memory(user_id, fact) VALUES (?, ?)", new String[]{"id"});
            ps.setString(1, userId);
            ps.setString(2, f);
            return ps;
        }, keys);
        Number id = keys.getKey();
        return new MemoryItem(id == null ? -1 : id.longValue(), f, java.time.Instant.now().toString());
    }

    /** @return false if the user has no fact with that id (users cannot touch each other's facts) */
    public boolean delete(String userId, long id) {
        return jdbc.update("DELETE FROM user_memory WHERE id=? AND user_id=?", id, userId) > 0;
    }

    public int clear(String userId) {
        return jdbc.update("DELETE FROM user_memory WHERE user_id=?", userId);
    }

    /** The user's facts as prompt text, with ids so the model can forget one. */
    public String forPrompt(String userId) {
        List<MemoryItem> items = list(userId);
        if (items.isEmpty()) {
            return "(nothing remembered yet)";
        }
        StringBuilder sb = new StringBuilder();
        for (MemoryItem m : items) {
            sb.append("- [id ").append(m.id()).append("] ").append(m.fact()).append('\n');
        }
        return sb.toString().trim();
    }
}
