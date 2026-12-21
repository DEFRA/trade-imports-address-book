package uk.gov.defra.trade.imports.addressbook.exceptions;

import java.io.Serializable;
import org.springframework.lang.Nullable;

/**
 * A kind of resource a request can ask for.
 *
 * @param type the resource's type, such as {@code address}
 * @param idName the name of the resource's id, or null when the kind has no id
 * @param notFoundDetail the text that says a resource of this kind was not found
 */
public record ResourceKind(String type, @Nullable String idName, String notFoundDetail)
    implements Serializable {}
