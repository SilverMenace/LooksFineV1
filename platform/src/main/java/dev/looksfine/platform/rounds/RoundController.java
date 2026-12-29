package dev.looksfine.platform.rounds;

import dev.looksfine.platform.auth.Player;
import dev.looksfine.platform.rounds.RoundService.Answer;
import dev.looksfine.platform.rounds.RoundService.AnswerResult;
import dev.looksfine.platform.rounds.RoundService.Challenges;
import dev.looksfine.platform.rounds.RoundService.HintView;
import dev.looksfine.platform.rounds.RoundService.ResultView;
import dev.looksfine.platform.rounds.RoundService.RoundSummary;
import dev.looksfine.platform.rounds.RoundService.RoundView;
import dev.looksfine.platform.rounds.RoundService.SubmissionView;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api")
public class RoundController {

    private static final Duration STREAM_LIMIT = Duration.ofMinutes(20);

    private final RoundService rounds;

    public RoundController(RoundService rounds) {
        this.rounds = rounds;
    }

    public record StartRequest(String app, String mode, Integer challenge) {
    }

    @GetMapping("/challenges")
    public Challenges challenges(Player player, @RequestParam(required = false) String app) {
        return rounds.challenges(player, app);
    }

    @GetMapping("/rounds")
    public List<RoundSummary> mine(Player player) {
        return rounds.mine(player);
    }

    @PostMapping("/rounds")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> start(Player player, @RequestBody StartRequest request) {
        return Map.of("id", rounds.start(player, request.app(), request.mode(), request.challenge()));
    }

    @GetMapping("/rounds/{id}")
    public RoundView round(Player player, @PathVariable long id) {
        return rounds.view(player, id);
    }

    @PostMapping("/rounds/{id}/hints")
    public HintView hint(Player player, @PathVariable long id) {
        return rounds.hint(player, id);
    }

    @PostMapping("/rounds/{id}/submissions")
    @ResponseStatus(HttpStatus.CREATED)
    public AnswerResult answer(Player player, @PathVariable long id, @RequestBody Answer answer) {
        return rounds.answer(player, id, answer);
    }

    @PostMapping("/rounds/{id}/reveal")
    public Map<String, Boolean> reveal(Player player, @PathVariable long id) {
        rounds.reveal(player, id);
        return Map.of("finished", true);
    }

    @GetMapping("/rounds/{id}/result")
    public ResultView result(Player player, @PathVariable long id) {
        return rounds.result(player, id);
    }

    @GetMapping("/submissions/{id}")
    public SubmissionView submission(Player player, @PathVariable long id) {
        return rounds.submission(player, id);
    }

    /**
     * Live progress for one submission, as server-sent events. The judge writes its progress into the jobs
     * table; this polls that row once a second and sends each change, then closes when there's a verdict.
     */
    @GetMapping(path = "/submissions/{id}/events", produces = "text/event-stream")
    public SseEmitter events(Player player, @PathVariable long id) {
        SubmissionView first = rounds.submission(player, id);
        SseEmitter emitter = new SseEmitter(STREAM_LIMIT.toMillis());
        Thread.ofVirtual().start(() -> {
            Instant deadline = Instant.now().plus(STREAM_LIMIT);
            SubmissionView last = null;
            SubmissionView current = first;
            try {
                while (Instant.now().isBefore(deadline)) {
                    if (!Objects.equals(current, last)) {
                        emitter.send(SseEmitter.event().name("progress").data(current));
                        last = current;
                    }
                    if (current.status().equals("DONE") || current.status().equals("FAILED")) {
                        break;
                    }
                    Thread.sleep(1000);
                    current = rounds.submission(player, id);
                }
                emitter.complete();
            } catch (IOException | IllegalStateException e) {
                emitter.completeWithError(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                emitter.complete();
            }
        });
        return emitter;
    }
}
