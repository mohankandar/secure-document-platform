package com.securedoc.platform.api.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every LexaVault component can be made by Spring: it has one constructor, or exactly one marked {@code @Autowired}. A
 * second constructor added for a test without the mark stops the whole app at start, and only a test that starts the
 * whole app would see it. Spring would also fall back to a constructor without parameters on its own, silently skipping
 * the one the app needs, so with more than one constructor the mark is always asked for.
 */
class BeansCanBeMadeTest {

    @Test
    void everyComponentHasAConstructorSpringCanChoose() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scan = new ClassPathScanningCandidateComponentProvider(true);
        List<String> unclear = new ArrayList<>();
        int components = 0;
        for (BeanDefinition found : scan.findCandidateComponents("com.securedoc")) {
            Class<?> type = Class.forName(found.getBeanClassName());
            components++;
            Constructor<?>[] constructors = type.getDeclaredConstructors();
            if (constructors.length == 1) continue;
            long marked = Arrays.stream(constructors).filter(c -> c.isAnnotationPresent(Autowired.class)).count();
            if (marked != 1) unclear.add(type.getName());
        }
        assertTrue(components > 100, "the scan found the components: " + components);
        assertEquals(List.of(), unclear, "constructors Spring can't choose between; mark the one the app uses @Autowired");
    }
}
