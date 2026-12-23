package vn.oks.shared.jobs;

/**
 * Work to do later in the {@code worker} role. Implement it as a record that can be written to JSON and read back.
 * <p>
 * A stored job names its class in full and can outlive a deployment: renaming or moving the class, or changing its
 * components, has to keep the jobs that are still waiting readable.
 */
public interface BackgroundJob {}
