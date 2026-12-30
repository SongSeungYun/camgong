package com.camgong.groupbuy;

import static com.camgong.support.GroupBuyBodies.json;
import static com.camgong.support.GroupBuyBodies.valid;
import static com.camgong.support.GroupBuyBodies.with;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.camgong.support.IntegrationTestBase;

/** 수령 장소(선택, 50자 이하): 개설·수정·상세에 값이 오가고, 비었거나 공백뿐이면 null 이다. */
class PickupPlaceIT extends IntegrationTestBase {

    private ResultActions create(Map<String, Object> body) throws Exception {
        return mockMvc.perform(post("/api/groupbuys").with(as(ORGANIZER)).contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    private long createOk(Map<String, Object> body) throws Exception {
        String location = create(body).andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    @Test
    void trimmedPlaceIsStoredAndShownInDetail() throws Exception {
        long id = createOk(with(valid(), "pickupPlace", "  행복기숙사 1층 로비 "));
        mockMvc.perform(get("/api/groupbuys/" + id).with(as(ORGANIZER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickupPlace").value("행복기숙사 1층 로비"));
    }

    @Test
    void missingOrBlankPlaceIsNull() throws Exception {
        create(valid()).andExpect(status().isCreated()).andExpect(jsonPath("$.pickupPlace").value(nullValue()));
        create(with(with(valid(), "title", "공백 장소"), "pickupPlace", " \u3000 ")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.pickupPlace").value(nullValue()));
    }

    @Test
    void fiftyCharactersPassAndFiftyOneAreRejected() throws Exception {
        create(with(valid(), "pickupPlace", "가".repeat(50))).andExpect(status().isCreated());
        create(with(with(valid(), "title", "긴 장소"), "pickupPlace", "가".repeat(51))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("pickupPlace"));
    }

    @Test
    void updateChangesAndClearsThePlace() throws Exception {
        long id = createOk(with(valid(), "pickupPlace", "A동 로비"));
        mockMvc.perform(put("/api/groupbuys/" + id).with(as(ORGANIZER)).contentType(MediaType.APPLICATION_JSON)
                        .content(json(with(valid(), "pickupPlace", "B동 로비"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pickupPlace").value("B동 로비"));
        mockMvc.perform(put("/api/groupbuys/" + id).with(as(ORGANIZER)).contentType(MediaType.APPLICATION_JSON)
                        .content(json(valid())))   // 본문에 없으면 지운 것(전체 교체)
                .andExpect(status().isOk()).andExpect(jsonPath("$.pickupPlace").value(nullValue()));
    }
}
