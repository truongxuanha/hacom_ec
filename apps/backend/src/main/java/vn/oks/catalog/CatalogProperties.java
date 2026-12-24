package vn.oks.catalog;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the catalog module ({@code oks.catalog.*}).
 *
 * @param rebuildPages whether every worker that starts has all product pages built again, once. An object, because deployment
 *     tools pass a variable that is not set as an empty one, which is none of the values of a primitive
 */
@ConfigurationProperties("oks.catalog")
public record CatalogProperties(@DefaultValue("false") Boolean rebuildPages) {}
