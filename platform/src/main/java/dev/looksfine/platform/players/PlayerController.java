package dev.looksfine.platform.players;

import dev.looksfine.platform.auth.Player;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class PlayerController {

    private static final int LEADERBOARD_SIZE = 50;

    private final PlayerStats stats;

    public PlayerController(PlayerStats stats) {
        this.stats = stats;
    }

    @GetMapping("/profile")
    public PlayerStats.Profile profile(Player player) {
        return stats.profile(player);
    }

    @GetMapping("/leaderboard")
    public List<PlayerStats.Entry> leaderboard(Player player) {
        return stats.leaderboard(player, LEADERBOARD_SIZE);
    }
}
