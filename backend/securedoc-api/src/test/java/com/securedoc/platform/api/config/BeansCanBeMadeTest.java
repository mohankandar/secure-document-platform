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
 * Every LexaVault component can be made by Spring: one constructor, or one marked {@code @Autowired}, or one without
 * parameters. A second constructor added for a test without the mark stops the whole app at start, and only a test that
 * starts the whole app would see it.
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
            boolean noParameters = Arrays.stream(constructors).anyMatch(c -> c.getParameterCount() == 0);
            if (marked != 1 && !(marked == 0 && noParameters)) unclear.add(type.getName());
        }
        assertTrue(components > 100, "the scan found the components: " + components);
        assertEquals(List.of(), unclear, "constructors Spring can't choose between; mark the one the app uses @Autowired");
    }
}
