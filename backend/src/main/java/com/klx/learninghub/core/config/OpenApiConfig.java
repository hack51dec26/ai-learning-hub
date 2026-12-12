package com.klx.learninghub.core.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI klxOpenApi() {
        return new OpenAPI()
                .info(new Info().title("KLX Learning Hub API").version("0.1")
                        .description("Sessões demo: envie X-Session-Email e X-Session-Role (um único role por pedido)."))
                .components(new Components()
                        .addSecuritySchemes("sessionEmail", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("X-Session-Email"))
                        .addSecuritySchemes("sessionRole", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("X-Session-Role")))
                .addSecurityItem(new SecurityRequirement().addList("sessionEmail").addList("sessionRole"));
    }
}
