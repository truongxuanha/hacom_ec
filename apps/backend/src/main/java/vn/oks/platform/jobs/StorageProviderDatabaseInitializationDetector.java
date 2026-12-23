package vn.oks.platform.jobs;

import java.util.Set;
import org.jobrunr.storage.StorageProvider;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitializationDetector;

/**
 * Makes JobRunr's storage wait for Flyway, which creates its tables. Listed in {@code META-INF/spring.factories}.
 * <p>
 * The storage provider of spring-modulith-events-jobrunr already says so itself; this also covers any other storage
 * provider, JobRunr's own included.
 */
class StorageProviderDatabaseInitializationDetector implements DependsOnDatabaseInitializationDetector {

    @Override
    public Set<String> detect(ConfigurableListableBeanFactory beanFactory) {
        return Set.of(beanFactory.getBeanNamesForType(StorageProvider.class, true, false));
    }
}
