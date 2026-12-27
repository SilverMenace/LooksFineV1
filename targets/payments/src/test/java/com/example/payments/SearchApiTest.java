package com.example.payments;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SearchApiTest extends ApiTest {

    @Test
    void listsMyTransfersNewestFirst() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "100.00");
        topUp(asha, "100.00");
        long first = pay(ravi, asha, "1.00", "Tea").get("id").asLong();
        long second = pay(asha, ravi, "2.00", "Cake").get("id").asLong();

        assertThat(ids(search(ravi))).containsExactly(second, first);
    }

    @Test
    void findsTransfersByNote() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "100.00");
        long rent = pay(ravi, asha, "40.00", "Rent for March").get("id").asLong();
        pay(ravi, asha, "3.00", "Coffee");

        assertThat(ids(search(ravi, "q", "rent"))).containsExactly(rent);
    }

    @Test
    void noteSearchTreatsWildcardsAsText() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "100.00");
        long half = pay(ravi, asha, "5.00", "50% deposit").get("id").asLong();
        pay(ravi, asha, "5.00", "500 stickers");

        assertThat(ids(search(ravi, "q", "50%"))).containsExactly(half);
    }

    @Test
    void filtersByDate() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "100.00");
        long id = pay(ravi, asha, "5.00", "Lunch").get("id").asLong();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        assertThat(ids(search(ravi, "from", today.toString(), "to", today.toString()))).containsExactly(id);
        assertThat(ids(search(ravi, "to", today.minusDays(2).toString()))).isEmpty();
        mvc.perform(get("/api/transfers?from=" + today + "&to=" + today.minusDays(1))
                        .header("Authorization", ravi.bearer()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyShowsTransfersIAmPartOf() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        TestUser meera = signup("Meera");
        topUp(asha, "100.00");
        pay(asha, meera, "9.00", "Flowers");

        assertThat(ids(search(ravi))).isEmpty();
    }

    private JsonNode search(TestUser user, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/transfers").header("Authorization", user.bearer());
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return body(mvc.perform(request).andExpect(status().isOk()));
    }

    private static List<Long> ids(JsonNode receipts) {
        List<Long> ids = new ArrayList<>();
        receipts.forEach(receipt -> ids.add(receipt.get("id").asLong()));
        return ids;
    }
}
