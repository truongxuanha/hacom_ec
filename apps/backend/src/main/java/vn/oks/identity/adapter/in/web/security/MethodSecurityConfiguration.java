package vn.oks.identity.adapter.in.web.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

/**
 * Turns on {@code @PreAuthorize}. It is apart from the web chain on purpose: that one exists only where there is a web
 * server, and without this a service called outside a request would run without the check, with nothing to say so.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class MethodSecurityConfiguration {}
