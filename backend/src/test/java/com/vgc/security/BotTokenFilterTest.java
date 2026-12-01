package com.vgc.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class BotTokenFilterTest {

    private MockHttpServletResponse call(String configured, String header) throws Exception {
        BotTokenFilter filter = new BotTokenFilter();
        ReflectionTestUtils.setField(filter, "botToken", configured);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/bot/attendance/winner");
        if (header != null) req.addHeader("X-Bot-Token", header);
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        filter.doFilter(req, res, chain);
        if (res.getStatus() == 200) verify(chain).doFilter(req, res);
        else verify(chain, never()).doFilter(req, res);
        return res;
    }

    @Test
    void blankConfiguredTokenRejectsEverything() throws Exception {
        assertEquals(401, call("", "").getStatus());
        assertEquals(401, call("", "CHANGEME").getStatus());
        assertEquals(401, call(null, "x").getStatus());
    }

    @Test
    void wrongOrMissingTokenRejected() throws Exception {
        assertEquals(401, call("secret", "other").getStatus());
        assertEquals(401, call("secret", null).getStatus());
    }

    @Test
    void correctTokenPasses() throws Exception {
        assertEquals(200, call("secret", "secret").getStatus());
    }
}
