package com.urlshortener;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@SpringBootApplication
public class UrlShortenerApplication {
    public static void main(String[] args) {
        SpringApplication.run(UrlShortenerApplication.class, args);
    }
}

// --- Model ---

class UrlEntry {
    private final String shortCode;
    private final String originalUrl;
    private final LocalDateTime createdAt;
    private final AtomicLong hitCount;

    public UrlEntry(String shortCode, String originalUrl) {
        this.shortCode = shortCode;
        this.originalUrl = originalUrl;
        this.createdAt = LocalDateTime.now();
        this.hitCount = new AtomicLong(0);
    }

    public void incrementHits() { hitCount.incrementAndGet(); }
    public String getShortCode() { return shortCode; }
    public String getOriginalUrl() { return originalUrl; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public long getHitCount() { return hitCount.get(); }
}

// --- DTOs ---

record ShortenRequest(String url) {}
record ShortenResponse(String shortCode, String shortUrl, String originalUrl) {}
record StatsResponse(String shortCode, String originalUrl, long hits, LocalDateTime createdAt) {}
record ErrorResponse(String error, String message) {}

// --- Controller ---

@RestController
@RequestMapping
class UrlShortenerController {

    private static final String BASE_URL = "http://localhost:8080";
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final int CODE_LENGTH = 6;

    private final Map<String, UrlEntry> store = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    @PostMapping("/shorten")
    public ResponseEntity<?> shorten(@RequestBody ShortenRequest request) {
        if (request.url() == null || request.url().isBlank()) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("invalid_url", "URL must not be blank."));
        }
        if (!request.url().startsWith("http://") && !request.url().startsWith("https://")) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("invalid_url", "URL must start with http:// or https://"));
        }

        String code = generateCode();
        store.put(code, new UrlEntry(code, request.url()));

        return ResponseEntity.ok(new ShortenResponse(
            code,
            BASE_URL + "/" + code,
            request.url()
        ));
    }

    @GetMapping("/{code}")
    public ResponseEntity<?> redirect(@PathVariable String code) {
        UrlEntry entry = store.get(code);
        if (entry == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("not_found", "Short URL not found."));
        }
        entry.incrementHits();
        return ResponseEntity.status(HttpStatus.FOUND)
            .location(URI.create(entry.getOriginalUrl()))
            .build();
    }

    @GetMapping("/stats/{code}")
    public ResponseEntity<?> stats(@PathVariable String code) {
        UrlEntry entry = store.get(code);
        if (entry == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("not_found", "Short URL not found."));
        }
        return ResponseEntity.ok(new StatsResponse(
            entry.getShortCode(),
            entry.getOriginalUrl(),
            entry.getHitCount(),
            entry.getCreatedAt()
        ));
    }

    @GetMapping("/all")
    public ResponseEntity<List<StatsResponse>> listAll() {
        List<StatsResponse> all = store.values().stream()
            .map(e -> new StatsResponse(e.getShortCode(), e.getOriginalUrl(), e.getHitCount(), e.getCreatedAt()))
            .sorted(Comparator.comparing(StatsResponse::createdAt).reversed())
            .toList();
        return ResponseEntity.ok(all);
    }

    @DeleteMapping("/{code}")
    public ResponseEntity<?> delete(@PathVariable String code) {
        if (store.remove(code) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("not_found", "Short URL not found."));
        }
        return ResponseEntity.noContent().build();
    }

    private String generateCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        do {
            sb.setLength(0);
            for (int i = 0; i < CODE_LENGTH; i++) {
                sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
        } while (store.containsKey(sb.toString()));
        return sb.toString();
    }
}
