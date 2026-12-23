package vn.oks.archfixture.demo.domain;

import org.springframework.util.Assert;

/**
 * Violates {@code DOMAIN_IS_FRAMEWORK_FREE}: a domain class that depends on Spring.
 * <p>
 * It uses a plain Spring utility, not a stereotype such as {@code @Service}: {@code @SpringBootApplication} scans
 * {@code vn.oks} and test classes are on the test classpath, so a stereotype would turn this class into a bean in every
 * {@code @SpringBootTest}.
 */
public class BadDomainService {

    public void rename(String name) {
        Assert.hasText(name, "name must not be blank");
    }
}
