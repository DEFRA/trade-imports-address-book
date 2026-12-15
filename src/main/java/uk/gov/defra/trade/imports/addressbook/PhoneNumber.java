package uk.gov.defra.trade.imports.addressbook;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A phone number is required, at most {@value #MAX_LENGTH} characters, and holds only digits,
 * spaces and {@code + ( ) -}. Each broken part reports its own message.
 */
@Documented
@Constraint(validatedBy = {})
@NotBlank(message = "Enter a phone number")
@Size(max = PhoneNumber.MAX_LENGTH, message = "Telephone number must be 20 characters or less")
@Pattern(
    regexp = PhoneNumber.ALLOWED_CHARACTERS,
    message = PhoneNumber.DISALLOWED_CHARACTERS_MESSAGE)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface PhoneNumber {

  int MAX_LENGTH = 20;

  String ALLOWED_CHARACTERS = "^[0-9 +()-]*$";

  String DISALLOWED_CHARACTERS_MESSAGE =
      "Enter a phone number, like 01632 960 001, 07700 900 982 or +44 808 157 0192";

  String message() default "Enter a phone number";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
