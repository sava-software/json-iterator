package systems.comodal.jsoniter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.FieldSource;
import systems.comodal.jsoniter.factories.JsonIteratorFactory;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

import static java.time.format.DateTimeFormatter.ISO_DATE_TIME;
import static java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME;
import static org.junit.jupiter.api.Assertions.*;

@ParameterizedClass
@FieldSource("systems.comodal.jsoniter.TestFactories#FACTORIES")
final class TestInstant {

  private final JsonIteratorFactory factory;

  TestInstant(final JsonIteratorFactory factory) {
    this.factory = factory;
  }

  @Test
  void testParseInstants() {
    var dateTime = "2018-03-31T13:43:19.82";
    var ji = factory.create('"' + dateTime + '"');
    assertEquals(ISO_DATE_TIME.withZone(ZoneOffset.UTC).parse(dateTime, Instant::from), ji.readDateTime());

    dateTime = "2018-03-15T01:23:44.349000Z";
    ji = factory.create('"' + dateTime + '"');
    assertEquals(Instant.parse(dateTime), ji.readDateTime());

    dateTime = "2018-04-07T18:27:12.646Z";
    ji = factory.create('"' + dateTime + '"');
    assertEquals(Instant.parse(dateTime), ji.readDateTime());

    dateTime = "2018-03-31T19:48:23.0752385Z";
    ji = factory.create('"' + dateTime + '"');
    assertEquals(Instant.parse(dateTime), ji.readDateTime());

    dateTime = "Fri, 04 Oct 2019 16:06:36 GMT";
    ji = factory.create('"' + dateTime + '"');
    assertEquals(RFC_1123_DATE_TIME.parse(dateTime, Instant::from), ji.readDateTime());
  }

  @Test
  void testParseRfc1123Instants() {
    // GMT takes the direct epoch computation; every case is compared against
    // the java.time formatter.
    for (final var dateTime : new String[]{
        "Thu, 01 Jan 1970 00:00:00 GMT",
        "Wed, 31 Dec 1969 23:59:59 GMT",
        "Sat, 29 Feb 2020 00:00:00 GMT",
        "Tue, 28 Feb 2023 23:59:59 GMT",
        "Fri, 04 Oct 2019 16:06:36 GMT",
        "Thu, 01 Mar 1900 12:00:00 GMT",
        "Fri, 31 Dec 2100 23:59:59 GMT",
        "Sun, 15 Aug 2049 07:30:05 GMT",
        "Sun, 01 Jan 2023 24:00:00 GMT"}) { // the end of the day
      assertEquals(RFC_1123_DATE_TIME.parse(dateTime, Instant::from),
          factory.create('"' + dateTime + '"').readDateTime(), dateTime
      );
    }
    // non-GMT zones fall back to ZoneId resolution
    for (final var dateTime : new String[]{
        "Fri, 04 Oct 2019 16:06:36 +0200",
        "Fri, 04 Oct 2019 16:06:36 -0830"}) {
      assertEquals(RFC_1123_DATE_TIME.parse(dateTime, Instant::from),
          factory.create('"' + dateTime + '"').readDateTime(), dateTime
      );
    }
  }

  @Test
  void test_fraction_digits() {
    // nine digits is full nanosecond precision
    assertEquals(Instant.parse("2019-10-04T16:06:36.123456789Z"),
        factory.create("\"2019-10-04T16:06:36.123456789Z\"").readDateTime()
    );
    // more than nine silently rolled the excess into the seconds
    assertThrows(DateTimeParseException.class,
        () -> factory.create("\"2019-10-04T16:06:36.1234567891Z\"").readDateTime()
    );
    // enough digits to overflow the int accumulator entirely
    assertThrows(DateTimeParseException.class,
        () -> factory.create("\"2019-10-04T16:06:36.12345678901234Z\"").readDateTime()
    );
  }

  @Test
  void testInvalidInstants() {
    assertThrows(DateTimeParseException.class, () -> factory.create("\"201x-03-15T01:23:44Z\"").readDateTime());
    assertThrows(DateTimeParseException.class, () -> factory.create("\"2018-0x-15T01:23:44Z\"").readDateTime());
    assertThrows(DateTimeParseException.class, () -> factory.create("\"2018-03-1xT01:23:44Z\"").readDateTime());
    assertThrows(DateTimeParseException.class, () -> factory.create("\"2018-03-15T0x:23:44Z\"").readDateTime());
    assertThrows(DateTimeParseException.class, () -> factory.create("\"2018-03-15T01:2x:44Z\"").readDateTime());
    assertThrows(DateTimeParseException.class, () -> factory.create("\"2018-03-15T01:23:4xZ\"").readDateTime());
    assertThrows(DateTimeParseException.class, () -> factory.create("\"tooshort\"").readDateTime());
  }

  @Test
  void testTruncatedInstants() {
    // fuzz-hardening regression: fixed-position field reads ran past the end
    // of a truncated value — a negative-length zone String on the RFC form,
    // stale buffer chars elsewhere — instead of rejecting
    for (final var dateTime : new String[]{
        // RFC-1123 cut off before, inside, and just after the seconds; no zone
        "Fri, 04 Oct 2019 16", "Fri, 04 Oct 2019 16:06", "Fri, 04 Oct 2019 16:06:36",
        "Fri, 04 Oct 2019 16:06:36 ",
        // ISO with a bare trailing fraction dot
        "2019-10-04T16:06:36.",
        // ISO offsets truncated mid-field
        "2019-10-04T16:06:36+", "2019-10-04T16:06:36+1",
        "2019-10-04T16:06:36+02:", "2019-10-04T16:06:36+02:3",
        "2019-10-04T16:06:36.5+", "2019-10-04T16:06:36.5+02:3"
    }) {
      assertThrows(DateTimeParseException.class, () -> factory.create('"' + dateTime + '"').readDateTime(), dateTime);
    }
    // the short hour-only offset form still parses
    assertEquals(Instant.parse("2019-10-04T14:06:36Z"), factory.create("\"2019-10-04T16:06:36+02\"").readDateTime());
    assertEquals(Instant.parse("2019-10-04T14:06:36.5Z"), factory.create("\"2019-10-04T16:06:36.5+02\"").readDateTime());
  }

  /// Inside a document, so that an index into the text differs from one into the source.
  private Instant read(final String text) {
    return factory.create("{\"createdAt\":\"" + text + "\"}").skipUntil("createdAt").readDateTime();
  }

  private int errorIndex(final String text) {
    final var ex = assertThrows(DateTimeParseException.class, () -> read(text), text);
    assertEquals(text, ex.getParsedString());
    final int index = ex.getErrorIndex();
    assertTrue(index >= 0 && index <= text.length(), () -> index + " in " + text);
    return index;
  }

  private void assertSameAsJdk(final LocalDate date) {
    final var time = date.atTime(19, 58, 7);
    final var utc = time.toInstant(ZoneOffset.UTC);
    assertEquals(utc, read(time.toString()));
    assertEquals(utc, read(time + "Z"));
    assertEquals(utc.plusMillis(250), read(time + ".25"));
    final var rfc = DateTimeFormatter.ofPattern("EEE, dd MMM uuuu HH:mm:ss ", Locale.US).format(time);
    assertEquals(utc, read(rfc + "GMT"));
    assertEquals(time.toInstant(ZoneOffset.ofHoursMinutes(-8, -30)), read(rfc + "-0830"));
  }

  @Test
  void test_dates_match_the_jdk() {
    for (final int year : new int[]{1900, 1969, 2000, 2023, 2024}) { // the leap year rules, and before 1970
      for (int month = 1; month <= 12; ++month) {
        final var yearMonth = YearMonth.of(year, month);
        assertSameAsJdk(yearMonth.atDay(1));
        assertSameAsJdk(yearMonth.atEndOfMonth());
      }
    }
    for (int day = 1; day <= 7; ++day) { // every day of the week
      assertSameAsJdk(LocalDate.of(2024, 9, day));
    }
  }

  @Test
  void test_offsets_match_the_jdk() {
    for (final var time : new String[]{"2019-10-04T16:06:36", "2019-10-04T16:06:36.000000001"}) {
      for (final var offset : new String[]{"+00:00", "-00:05", "+02:00", "-02:30", "+05:45", "-11:09", "+17:59", "-18:00"}) {
        assertEquals(OffsetDateTime.parse(time + offset).toInstant(), read(time + offset), time + offset);
      }
    }
    final var time = LocalDate.of(2019, 10, 4).atTime(16, 6, 36);
    for (final var zone : new String[]{"Z", "UTC", "EET", "GMT+02:00", "America/New_York"}) {
      assertEquals(time.atZone(ZoneId.of(zone)).toInstant(), read("Fri, 04 Oct 2019 16:06:36 " + zone), zone);
    }
  }

  @Test
  void test_every_field_rejects_a_character_that_is_not_a_digit() {
    final var fraction = "2018-03-31T13:43:19.82+05:30";
    final var offset = "2018-03-31T13:43:19-05:30";
    final var rfc = "Fri, 04 Oct 2019 16:06:36 GMT";
    for (final char c : "/:x".toCharArray()) { // the neighbours of the digits, and a letter
      for (final var text : new String[]{fraction, offset, rfc}) {
        for (int i = 0; i < text.length(); ++i) {
          if (Character.isDigit(text.charAt(i))) {
            final var invalid = text.substring(0, i) + c + text.substring(i + 1);
            assertEquals(i, errorIndex(invalid), invalid);
          }
        }
      }
      assertEquals(22, errorIndex(fraction.replace('+', c)));
      assertEquals(19, errorIndex("2018-03-31T13:43:19" + c + "05:30"));
      assertEquals(0, errorIndex(c + "ri, 04 Oct 2019 16:06:36 GMT"));
    }
    assertEquals(20, errorIndex("2018-03-31T13:43:19."));
    errorIndex("2018-03-31T13:43:19.1234567890"); // one digit more than nanoseconds
  }

  @Test
  void test_the_public_rfc_1123_parser_reads_from_an_offset() {
    final var valid = "Fri, 04 Oct 2019 16:06:36 GMT";
    final var parser = InstantParser.RFC_1123_INSTANT_PARSER;
    assertEquals(RFC_1123_DATE_TIME.parse(valid, Instant::from), parser.apply(("12" + valid + "3").toCharArray(), 2, valid.length()));
    final var invalid = valid.replace("2019", "x019");
    final var ex = assertThrows(DateTimeParseException.class, () -> parser.apply(("12" + invalid + "3").toCharArray(), 2, invalid.length()));
    assertEquals(invalid, ex.getParsedString());
    assertEquals(12, ex.getErrorIndex());
  }

  @Test
  void test_names_must_match_in_every_letter() {
    for (final var month : new String[]{"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"}) {
      for (int i = 0; i < 3; ++i) {
        final var invalid = month.substring(0, i) + 'x' + month.substring(i + 1);
        final int index = errorIndex("Fri, 04 " + invalid + " 2019 16:06:36 GMT");
        assertTrue(index >= 8 && index <= 10, () -> index + " for " + invalid);
      }
    }
    for (final var zone : new String[]{"xMT", "GxT", "GMx"}) {
      assertThrows(DateTimeException.class, () -> read("Fri, 04 Oct 2019 16:06:36 " + zone), zone);
    }
  }

  /// What java.time reads once the zone, or the minutes of the offset, are added; null if nothing.
  private static Instant completed(final String prefix) {
    final var time = LocalDate.of(2019, 10, 4).atTime(16, 6, 36);
    try {
      if (prefix.startsWith("Fri")) {
        return prefix.length() < 27 ? null : time.atZone(ZoneId.of(prefix.substring(26))).toInstant();
      } else if (prefix.length() < 19 || prefix.endsWith(".")) {
        return null;
      } else {
        return OffsetDateTime.parse(prefix.lastIndexOf('+') > 0 ? prefix + ":00" : prefix + 'Z').toInstant();
      }
    } catch (final DateTimeException e) {
      return null;
    }
  }

  @Test
  void test_a_value_cut_short_is_not_read_past_its_end() {
    for (final var text : new String[]{
        "2019-10-04T16:06:36+02:30", "2019-10-04T16:06:36.123456789+02:30", "Fri, 04 Oct 2019 16:06:36 +0230"}) {
      for (int len = 1; len < text.length(); ++len) {
        final var prefix = text.substring(0, len);
        final var ji = factory.create("[\"" + text + "\",\"" + prefix + "\"]");
        assertTrue(ji.readArray());
        ji.readDateTime();
        assertTrue(ji.readArray());
        final char[] exact = prefix.toCharArray(); // nothing to read past the end
        final var expected = completed(prefix);
        if (expected == null) {
          assertThrows(DateTimeException.class, ji::readDateTime, prefix);
          assertThrows(DateTimeException.class, () -> InstantParser.INSTANT_PARSER.apply(exact, 0, exact.length), prefix);
        } else {
          assertEquals(expected, ji.readDateTime(), prefix);
          assertEquals(expected, InstantParser.INSTANT_PARSER.apply(exact, 0, exact.length), prefix);
        }
      }
    }
  }

  @Test
  void test_an_empty_string_is_no_instant() {
    assertNull(read(""));
  }

  @Test
  void test_text_after_the_offset_is_ignored() {
    final var utc = Instant.parse("2019-10-04T16:06:36Z");
    for (final var text : new String[]{
        "2019-10-04T16:06:36Zx", "2019-10-04T16:06:36.0Z[UTC]",
        "2019-10-04T18:06:36+02:00[Europe/Paris]", "2019-10-04T14:06:36.0-02:00x"}) {
      assertEquals(utc, read(text), text);
      assertStrictSameAsJdk(text);
      assertNull(InstantFuzz.jdkInstant(text), text);
    }
  }

  @Test
  void test_only_a_zone_other_than_gmt_checks_the_ranges() {
    final var thirtyFirst = LocalDate.of(2023, 2, 1).plusDays(30).atTime(0, 0).toInstant(ZoneOffset.UTC);
    assertEquals(thirtyFirst, read("2023-02-31T00:00:00Z"));
    assertEquals(thirtyFirst, read("Fri, 31 Feb 2023 00:00:00 GMT"));
    final var end = LocalDate.of(2023, 2, 28).atTime(0, 0).plusHours(25).plusMinutes(60).plusSeconds(60);
    assertEquals(end.toInstant(ZoneOffset.UTC), read("2023-02-28T25:60:60Z"));
    assertEquals(end.toInstant(ZoneOffset.UTC), read("Tue, 28 Feb 2023 25:60:60 GMT"));
    for (final var text : new String[]{"Fri, 31 Feb 2023 00:00:00 +0000", "Tue, 28 Feb 2023 25:00:00 +0000"}) {
      assertThrows(DateTimeException.class, () -> read(text), text);
    }
  }

  private void assertStrictSameAsJdk(final String text) {
    // the next value shows that the whole string was consumed
    final var ji = factory.create("{\"createdAt\":\"" + text + "\",\"next\":7}").skipUntil("createdAt");
    final char[] exact = text.toCharArray(); // nothing to read past the end
    final var expected = InstantFuzz.jdkInstant(text);
    if (expected == null) {
      final var ex = assertThrows(DateTimeParseException.class, ji::readInstant, text);
      assertEquals(text, ex.getParsedString());
      assertThrows(DateTimeParseException.class, () -> InstantParser.parseStrict(exact, 0, exact.length), text);
    } else {
      assertEquals(expected, ji.readInstant(), text);
      assertEquals(expected, InstantParser.parseStrict(exact, 0, exact.length), text);
      assertEquals(7, ji.skipUntil("next").readInt(), text);
    }
  }

  @Test
  void test_strict_reads_what_the_jdk_reads() {
    for (final var text : new String[]{
        "2019-10-04T16:06:36Z", "2019-10-04T16:06:36.5Z", "2019-10-04T16:06:36.123456789Z",
        "2019-10-04T16:06:36+05:30", "2019-10-04T16:06:36.000000001-18:00", "2019-10-04T16:06:36+05:30:15",
        "2019-10-04T16:06:36-00:00", "2019-10-04t16:06:36z", "2019-10-04T16:06:36.Z",
        "2024-02-29T23:59:59Z", "2023-01-01T24:00:00Z", "2016-12-31T23:59:60Z",
        "0000-02-29T00:00:00Z", "-0001-10-04T16:06:36Z", "+12019-10-04T16:06:36Z",
        "Fri, 04 Oct 2019 16:06:36 GMT", "Fri, 4 Oct 2019 16:06:36 +0200", "04 Oct 2019 16:06:36 GMT",
        "4 Oct 2019 16:06 -0830", "+4 Oct 2019 16:06:36 GMT", "fri, 04 oct 2019 16:06:36 gmt"}) {
      assertNotNull(InstantFuzz.jdkInstant(text), text);
      assertStrictSameAsJdk(text);
    }
    for (final var text : new String[]{
        "", "Z", "2019", "2019-10-04", "2019-10-04T16:06Z", "2019-10-04T16:06:36", "2019-10-04 16:06:36Z",
        "2019-10-04T16:06:36.1234567891Z",
        "2023-02-29T00:00:00Z", "1900-02-29T00:00:00Z", "2023-01-01T24:00:01Z", "2019-10-04T16:06:36+18:01",
        "Fri, 04 Oct 2019 16:06:36 GMTx", "Fri, 04 Oct 2019 16:06:36 UTC", "Mon, 04 Oct 2019 16:06:36 GMT",
        "Fri, 31 Feb 2023 00:00:00 GMT"}) {
      assertNull(InstantFuzz.jdkInstant(text), text);
      assertStrictSameAsJdk(text);
    }
    // rejected by JDK 25, read by 27
    for (final var offset : new String[]{"+05", "-0530", "+053015"}) {
      assertStrictSameAsJdk("2019-10-04T16:06:36" + offset);
    }
  }

  @Test
  void test_strict_field_ranges_match_the_jdk() {
    for (final var year : new String[]{"1900", "2000", "2023", "2024"}) {
      for (int month = 0; month <= 13; ++month) {
        for (final int day : new int[]{0, 1, 28, 29, 30, 31, 32}) {
          assertStrictSameAsJdk(String.format(Locale.ROOT, "%s-%02d-%02dT19:58:07Z", year, month, day));
        }
      }
    }
    for (final var field : new String[]{"%02d:58:07Z", "19:%02d:07Z", "19:58:%02dZ", "19:58:07+%02d:30", "19:58:07-05:%02d"}) {
      for (int value = 0; value < 100; ++value) {
        assertStrictSameAsJdk("2019-10-04T" + String.format(Locale.ROOT, field, value));
      }
    }
  }

  @Test
  void test_strict_with_any_character_changed_matches_the_jdk() {
    for (final var text : new String[]{
        "2019-10-04T16:06:36Z", "2019-10-04T16:06:36.123456789+05:30", "-0001-10-04T16:06:36Z",
        "Fri, 04 Oct 2019 16:06:36 GMT", "4 Oct 2019 16:06 -0830"}) {
      for (int i = 0; i < text.length(); ++i) {
        for (final char c : "019/:+-.TZ \u0660\u00e9".toCharArray()) {
          assertStrictSameAsJdk(text.substring(0, i) + c + text.substring(i + 1));
          assertStrictSameAsJdk(text.substring(0, i) + c + text.substring(i));
        }
        assertStrictSameAsJdk(text.substring(0, i) + text.substring(i + 1));
        assertStrictSameAsJdk(text.substring(0, i));
      }
    }
  }

  @Test
  void test_strict_reads_null_and_rejects_other_types() {
    assertNull(factory.create("null").readInstant());
    assertThrows(JsonException.class, () -> factory.create("1570205196").readInstant());
  }
}
