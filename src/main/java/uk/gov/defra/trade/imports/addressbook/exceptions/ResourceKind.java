package uk.gov.defra.trade.imports.addressbook.exceptions;

import org.springframework.lang.Nullable;

/**
 * A kind of resource a caller can be refused.
 *
 * @param type the resource type a refusal is logged with, such as {@code address}
 * @param idName the name a refused resource id is logged under, or null when the kind has no id
 * @param notFoundDetail the text shown to a caller refused a resource of this kind
 */
public record ResourceKind(String type, @Nullable String idName, String notFoundDetail) {}
