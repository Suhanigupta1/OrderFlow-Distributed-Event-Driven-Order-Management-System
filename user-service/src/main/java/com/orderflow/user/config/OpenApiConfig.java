package com.orderflow.user.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@OpenAPIDefinition(info = @Info(title = "OrderFlow User Service", version = "v1",
        description = "Register and log in, then paste the access token into Authorize. "
                + "Keep the latest refresh token for rotation or logout."))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class OpenApiConfig {
    @Bean
    OpenAPI userApi() {
        var problem = new ObjectSchema()
                .addProperty("type", new StringSchema())
                .addProperty("title", new StringSchema())
                .addProperty("status", new IntegerSchema())
                .addProperty("detail", new StringSchema())
                .addProperty("instance", new StringSchema())
                .addProperty("code", new StringSchema())
                .addProperty("fields", new ArraySchema().items(new StringSchema()));
        var components = new Components().addSchemas("ApiProblem", problem)
                .addResponses("InvalidRequest", error("400", "INVALID_REQUEST", "Malformed JSON or invalid fields."))
                .addResponses("DuplicateEmail", error("409", "EMAIL_ALREADY_EXISTS", "Email is already registered."))
                .addResponses("BadCredentials", error("401", "INVALID_CREDENTIALS", "Invalid email or password."))
                .addResponses("BadRefresh", error("401", "INVALID_REFRESH_TOKEN", "Invalid or expired refresh token."))
                .addResponses("SigningFailure", error("500", "TOKEN_ISSUANCE_FAILED", "Token issuance failed."))
                .addResponses("Unauthorized", error("401", null, "Authentication required."))
                .addResponses("Forbidden", error("403", null, "Access denied."));
        return new OpenAPI().components(components);
    }

    private ApiResponse error(String status, String code, String detail) {
        var example = new java.util.LinkedHashMap<String, Object>();
        example.put("status", Integer.parseInt(status));
        example.put("detail", detail);
        if (code != null) example.put("code", code);
        var media = new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiProblem")).example(example);
        return new ApiResponse().description(detail).content(new Content().addMediaType("application/problem+json", media));
    }
}
