package vn.oks.identity.domain;

import org.jmolecules.ddd.annotation.ValueObject;

/** The roles there are. The database stores these names, so a published one is never renamed. */
@ValueObject
public enum RoleCode {
    ADMINISTRATOR,
    PRODUCT_MANAGER,
    CONTENT_EDITOR,
    CONTENT_APPROVER,
    SALES
}
