package com.example.encurtador.service;

import com.example.encurtador.repository.LinkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class LinkServiceTest {

    private LinkRepository repository;
    private LinkService service;

    @BeforeEach
    void setUp() {
        repository = mock(LinkRepository.class);
        service = new LinkService(repository);
    }

    @Test
    void shouldCreateShortLink() {
        String originalUrl = "https://example.com";
        String hash = service.createShortLink(originalUrl);

        assertNotNull(hash);
        assertEquals(6, hash.length());
        
        verify(repository, times(1)).save(hash, originalUrl);
    }

    @Test
    void shouldReturnOriginalUrlAndIncrementMetrics() {
        when(repository.findUrlByHash("hash12")).thenReturn("https://example.com");

        String url = service.getOriginalUrl("hash12");

        assertEquals("https://example.com", url);
        verify(repository).incrementClicks("hash12");
    }

    @Test
    void shouldReturnNullWhenUrlNotFound() {
        when(repository.findUrlByHash("invalid")).thenReturn(null);

        String url = service.getOriginalUrl("invalid");

        assertNull(url);
        verify(repository, never()).incrementClicks(anyString());
    }

    @Test
    void shouldReturnLinkMetrics() {
        when(repository.getClicks("hash12")).thenReturn(15);

        int metrics = service.getLinkMetrics("hash12");

        assertEquals(15, metrics);
    }
}
