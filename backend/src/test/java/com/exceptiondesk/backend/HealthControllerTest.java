package com.exceptiondesk.backend;

import com.exceptiondesk.backend.controller.HealthController;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HealthControllerTest {
    @Test void healthIsAvailable() throws Exception {
        MockMvcBuilders.standaloneSetup(new HealthController()).build()
                .perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(content().string("ExceptionDesk backend is running"));
    }
}
