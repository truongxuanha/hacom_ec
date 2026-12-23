/**
 * Paging and sorting of lists.
 * <ul>
 *   <li>Public pages need stable URLs: {@code ?page=1&size=24}, answered with a {@link vn.oks.shared.paging.Page}.</li>
 *   <li>Admin and internal lists use keyset paging: {@code ?cursor=<opaque>&size=50}, answered with a
 *       {@link vn.oks.shared.paging.CursorPage}.</li>
 *   <li>{@code ?sort=-updatedAt,name} is read by {@link vn.oks.shared.paging.SortSpec}.</li>
 * </ul>
 */
@NullMarked
package vn.oks.shared.paging;

import org.jspecify.annotations.NullMarked;
