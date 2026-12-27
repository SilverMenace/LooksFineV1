package dev.looksfine.platform.interview;

import dev.looksfine.platform.auth.Player;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rounds/{id}/interview")
public class InterviewController {

    private final InterviewService interviews;

    public InterviewController(InterviewService interviews) {
        this.interviews = interviews;
    }

    public record AnswerRequest(String answer) {
    }

    @GetMapping
    public InterviewService.View view(Player player, @PathVariable long id) {
        return interviews.view(player, id);
    }

    @PostMapping
    public InterviewService.View start(Player player, @PathVariable long id) {
        return interviews.start(player, id);
    }

    @PostMapping("/answers")
    public InterviewService.View answer(Player player, @PathVariable long id, @RequestBody AnswerRequest request) {
        return interviews.answer(player, id, request.answer());
    }
}
