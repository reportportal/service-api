package com.epam.reportportal.base.core.tms.validation;

/**
 * Validation group for constraints that apply only when an entity is created (including duplication), not when it is
 * partially updated. Validate the request body with {@code @Validated({Default.class, OnCreate.class})} on such
 * endpoints; PATCH endpoints keep plain {@code @Valid} and skip these constraints.
 */
public interface OnCreate {

}
