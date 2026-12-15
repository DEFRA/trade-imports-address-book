package uk.gov.defra.trade.imports.addressbook;

public final class PhoneNumberRule {

  public static final String ALLOWED_CHARACTERS = "^[0-9 +()-]*$";

  public static final String DISALLOWED_CHARACTERS_MESSAGE =
      "Enter a phone number in the correct format, like 01632 960 001 or +44 808 157 0192";

  private PhoneNumberRule() {}
}
