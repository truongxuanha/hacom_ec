package vn.oks.archfixture.demo.domain;

import org.springframework.stereotype.Service;

/**
 * Violates {@code DOMAIN_IS_FRAMEWORK_FREE}: a domain class that carries a Spring stereotype.
 */
@Service
public class BadDomainService {}
