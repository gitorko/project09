package com.demo.project09.service;

import com.demo.project09.dto.SectionInfo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.regex.Pattern;

@Service
public class SectionService {

    private static final Pattern VALID = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,49}$");

    private static final String SELECT = """
            SELECT s.name, s.description, s.created_at,
                   count(d.id) AS docs,
                   count(d.id) FILTER (WHERE d.status = 'DONE') AS ready
            FROM rag_section s LEFT JOIN rag_document d ON d.section = s.name
            """;

    private final JdbcTemplate jdbc;

    public SectionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public static String normalize(String name) {
        String n = name == null ? "" : name.trim().toLowerCase();
        if (!VALID.matcher(n).matches()) {
            throw new IllegalArgumentException(
                    "Invalid section name. Use 1-50 chars: lowercase letters, digits, '-' or '_', starting with a letter or digit");
        }
        return n;
    }

    /** @throws org.springframework.dao.DuplicateKeyException if it already exists */
    public SectionInfo create(String name, String description) {
        String n = normalize(name);
        jdbc.update("INSERT INTO rag_section(name, description) VALUES (?, ?)", n, description);
        return get(n);
    }

    public List<SectionInfo> list() {
        return jdbc.query(SELECT + " GROUP BY s.name ORDER BY s.name", (rs, i) -> map(rs));
    }

    /** @throws NoSuchElementException if the section does not exist */
    public SectionInfo get(String name) {
        return jdbc.query(SELECT + " WHERE s.name = ? GROUP BY s.name", (rs, i) -> map(rs), normalize(name))
                .stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("Section not found: " + name));
    }

    private static SectionInfo map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new SectionInfo(rs.getString("name"), rs.getString("description"), rs.getInt("docs"),
                rs.getInt("ready"), rs.getTimestamp("created_at").toInstant().toString());
    }
}
