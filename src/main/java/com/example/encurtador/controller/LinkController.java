package com.example.encurtador.controller;

import com.bedrock.web.BedrockController;
import com.bedrock.web.BedrockGet;
import com.bedrock.web.BedrockPost;
import com.bedrock.core.Context;
import com.example.encurtador.controller.dto.LinkRequest;
import com.example.encurtador.service.LinkService;
import java.util.Map;

@BedrockController
public class LinkController {
    private final LinkService linkService;

    public LinkController(LinkService linkService) {
        this.linkService = linkService;
    }

    @BedrockPost("/api/links")
    public void create(Context ctx) {
        LinkRequest req = ctx.bodyAs(LinkRequest.class);
        
        if (req == null || req.url() == null || req.url().isEmpty()) {
            ctx.badRequest("Missing 'url' in JSON body");
            return;
        }
        
        String originalUrl = req.url().startsWith("http") ? req.url() : "https://" + req.url();
        String hash = linkService.createShortLink(originalUrl);
        
        ctx.created(Map.of(
            "hash", hash,
            "shortUrl", "http://localhost:8080/go/" + hash
        ));
    }

    @BedrockGet("/api/links/metrics/{hash}")
    public void metrics(Context ctx) {
        String hash = ctx.pathParam("hash");
        int clicks = linkService.getLinkMetrics(hash);
        ctx.ok(Map.of(
            "hash", hash,
            "clicks", clicks
        ));
    }
}
