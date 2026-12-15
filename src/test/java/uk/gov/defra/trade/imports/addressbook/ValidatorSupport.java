package uk.gov.defra.trade.imports.addressbook;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

public final class ValidatorSupport {

  private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

  private ValidatorSupport() {}

  public static Validator validator() {
    return VALIDATOR;
  }

  public static String repeatedText(int length) {
    return "a".repeat(length);
  }

  public static String phoneNumberOfLength(int length) {
    return "+44 (0) 1632-960 001".repeat(length / 20 + 1).substring(0, length);
  }
}
