package vn.oks.delivery.adapter.out.http;

import java.util.List;
import vn.oks.delivery.application.PagePath;
import vn.oks.delivery.application.port.out.EdgeCache;

/** Without Cloudflare: visitors get their pages from the storefront itself. */
final class NoEdgeCache implements EdgeCache {

    @Override
    public void purge(List<PagePath> pages) {}
}
