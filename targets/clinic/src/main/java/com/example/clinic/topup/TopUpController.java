package com.example.clinic.topup;

import com.example.clinic.topup.TopUpService.TopUpResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Called by the (pretend) payment provider when a patient adds credit. */
@RestController
public class TopUpController {

    private final TopUpService topUpService;

    public TopUpController(TopUpService topUpService) {
        this.topUpService = topUpService;
    }

    @PostMapping("/api/webhooks/top-up")
    public TopUpResult topUp(@RequestBody byte[] body,
            @RequestHeader(name = "X-Signature", required = false) String signature) {
        return topUpService.handle(body, signature);
    }
}
