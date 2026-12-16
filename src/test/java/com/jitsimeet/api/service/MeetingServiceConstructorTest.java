package com.jitsimeet.api.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.lang.reflect.Constructor;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MeetingServiceConstructorTest {
    @Test
    void springInjectionConstructorIsExplicitWhenCompatibilityOverloadExists() {
        long injectableConstructors = Arrays.stream(MeetingService.class.getDeclaredConstructors())
                .filter(constructor -> constructor.isAnnotationPresent(Autowired.class))
                .count();

        assertEquals(1, injectableConstructors);
    }
}
