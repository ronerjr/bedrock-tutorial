package com.example.encurtador.repository;

import com.bedrock.jdbc.BedrockJdbc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

public class LinkRepositoryTest {

    private BedrockJdbc jdbc;
    private LinkRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(BedrockJdbc.class);
        repository = new LinkRepository(jdbc);
    }

    @Test
    void shouldSaveUrl() {
        repository.save("hash12", "https://example.com");
        verify(jdbc).update("INSERT INTO links (hash, original_url, clicks) VALUES (?, ?, 0)", "hash12", "https://example.com");
    }

    @Test
    void shouldFindUrlByHash() {
        when(jdbc.queryForObject(anyString(), any(), eq("hash12")))
            .thenReturn(Optional.of("https://example.com"));

        String url = repository.findUrlByHash("hash12");

        assertEquals("https://example.com", url);
    }
}
