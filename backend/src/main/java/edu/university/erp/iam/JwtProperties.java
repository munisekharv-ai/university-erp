package edu.university.erp.iam;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "erp.jwt")
public record JwtProperties(String secret, long ttlMinutes) {
}
