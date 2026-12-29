import XCTest
@testable import PocketLedger

final class CurrencyEditingTests: XCTestCase {
    func testMinorUnitParsingRejectsExcessPrecisionAndOverflow() {
        let locale = Locale(identifier: "en_US_POSIX")
        for text in ["1.234", "1.", ".25", "1.2.3", "2oops", "--1", "92233720368547758.08", "-92233720368547758.09"] {
            XCTAssertNil(Money.parse(text, currency: .usd, locale: locale), text)
        }
        XCTAssertNil(Money.parse("1.0", currency: .lbp, locale: locale))
        XCTAssertEqual(Money.parse("92233720368547758.07", currency: .usd, locale: locale)?.minorUnits, Int64.max)
        XCTAssertEqual(Money.parse("-92233720368547758.08", currency: .eur, locale: locale)?.minorUnits, Int64.min)
        XCTAssertEqual(Money.parse(" +12,500 ", currency: .lbp, locale: locale)?.minorUnits, 12_500)
        XCTAssertEqual(Money.parse("١٢.٣", currency: .usd, locale: locale)?.minorUnits, 1_230)
    }

    func testFormattingWhileTypingPreservesPartialDecimals() {
        let locale = Locale(identifier: "en_US")
        for (input, expected) in [("", ""), ("-", "-"), ("1234", "1,234"),
                                  ("1234.", "1,234."), ("1234.00", "1,234.00"),
                                  ("-1234.5", "-1,234.5"), ("1,234.5", "1,234.5")] {
            XCTAssertEqual(LedgerCurrency.usd.formattedEditingInput(input, locale: locale), expected)
        }
    }

    func testFormattingWhileTypingUsesLocaleSeparators() {
        let locale = Locale(identifier: "de_DE")
        let formatted = LedgerCurrency.eur.formattedEditingInput("1234,50", locale: locale)
        XCTAssertEqual(formatted, "1.234,50")
        XCTAssertEqual(Money.parse(formatted, currency: .eur, locale: locale)?.minorUnits, 123450)
        XCTAssertEqual(LedgerCurrency.lbp.formattedEditingInput("1234567", locale: Locale(identifier: "en_US")), "1,234,567")
    }
}
