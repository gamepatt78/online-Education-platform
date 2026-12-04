package com.learnspace.backend.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(info = @Info(
        title = "Learnspace API",
        version = "v1",
        description = "Spring Boot API migration for the Learnspace education platform."
))
public class OpenApiConfiguration {
}
