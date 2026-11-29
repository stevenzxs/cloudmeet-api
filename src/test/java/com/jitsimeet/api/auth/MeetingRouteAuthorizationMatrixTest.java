package com.jitsimeet.api.auth;

import com.jitsimeet.api.controller.BannerLogoController;
import com.jitsimeet.api.controller.MeetingController;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MeetingRouteAuthorizationMatrixTest {
    @Test
    void allMeetingAndBannerLogoControllerMappingsAreInProtectedNamespace() {
        assertMappings(MeetingController.class);
        assertMappings(BannerLogoController.class);
    }

    private void assertMappings(Class<?> controllerType) {
        var detected = new org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping();
        var appContext = new org.springframework.context.support.StaticApplicationContext();
        Object controller = controllerType == MeetingController.class
                ? org.mockito.Mockito.mock(MeetingController.class) : org.mockito.Mockito.mock(BannerLogoController.class);
        appContext.getBeanFactory().registerSingleton("controller", controller);
        detected.setApplicationContext(appContext);
        detected.afterPropertiesSet();
        var paths = detected.getHandlerMethods().keySet().stream().flatMap(info -> info.getPatternValues().stream()).toList();
        assertTrue(!paths.isEmpty(), "Expected route mappings for " + controllerType.getSimpleName());
        assertTrue(paths.stream().allMatch(path -> path.startsWith("/open/desktop/meetings")),
                "Unexpected unprotected controller route: " + paths);
    }
}
