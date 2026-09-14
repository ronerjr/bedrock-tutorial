package com.example.encurtador.repository;

import com.bedrock.ioc.BedrockComponent;
import com.bedrock.jdbc.BedrockJdbc;
import java.util.Optional;

@BedrockComponent
public class LinkRepository {

    private final BedrockJdbc jdbc;

    public LinkRepository(BedrockJdbc jdbc) {
        this.jdbc = jdbc;
    }

    public void save(String hash, String originalUrl) {
        jdbc.update("INSERT INTO links (hash, original_url, clicks) VALUES (?, ?, 0)", hash, originalUrl);
    }

    public String findUrlByHash(String hash) {
        Optional<String> url = jdbc.queryForObject(
            "SELECT original_url FROM links WHERE hash = ?", 
            rs -> rs.getString("original_url"), 
            hash
        );
        return url.orElse(null);
    }

    public void incrementClicks(String hash) {
        jdbc.update("UPDATE links SET clicks = clicks + 1 WHERE hash = ?", hash);
    }

    public int getClicks(String hash) {
        Optional<Integer> clicks = jdbc.queryForObject(
            "SELECT clicks FROM links WHERE hash = ?", 
            rs -> rs.getInt("clicks"), 
            hash
        );
        return clicks.orElse(0);
    }
}
