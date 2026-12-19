package vn.oks.identity.adapter.in.web.security;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Validates {@link AdminSessionProperties} at startup. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AdminSessionProperties.class)
class AdminSessionConfiguration {}
