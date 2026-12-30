import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif
import LedgerShared

/// Quote requests contain the metal symbol and USD denomination; network metadata such as IP is also exposed to the provider.
/// Ledger holdings and account data stay on device.
actor MetalPriceService {
    static let shared = MetalPriceService()

    enum QuoteError: LocalizedError {
        case invalidResponse
        case serverStatus(Int)
        case invalidQuote

        var errorDescription: String? {
            switch self {
            case .invalidResponse: "The price provider returned an invalid response."
            case .serverStatus: "The price provider is unavailable. Try again later or enter a manual price."
            case .invalidQuote: "The price provider returned an unusable quote."
            }
        }
    }

    private let session: URLSession
    private var quotes: [String: MetalQuote] = [:]
    private var requests: [String: Task<MetalQuote, Error>] = [:]

    init(session: URLSession = .shared) {
        self.session = session
    }

    func fetch(
        metal: PreciousMetal,
        cached: MetalQuote? = nil,
        force: Bool = false,
        now: Date = .now
    ) async throws -> MetalQuote {
        guard let symbol = LedgerMetalQuotes.shared.symbolForMetal(metal: metal.rawValue),
              let endpoint = LedgerMetalQuotes.shared.endpointUrl(metal: metal.rawValue) else {
            throw QuoteError.invalidQuote
        }
        let savedQuotes: [MetalQuote] = [quotes[symbol], cached].compactMap { $0 }
        let usableQuotes = savedQuotes.filter { quote in
            guard quote.metal == metal, !quote.usdPricePerTroyOunce.isNaN,
                  quote.usdPricePerTroyOunce > Decimal.zero,
                  quote.usdPricePerTroyOunce < Decimal(1_000_000) else { return false }
            return quote.fetchedAt <= now.addingTimeInterval(300)
        }
        let candidate = usableQuotes.max { $0.fetchedAt < $1.fetchedAt }
        if let candidate,
           now < candidate.nextRefreshAt || (!force && now.timeIntervalSince(candidate.fetchedAt) < 900) {
            quotes[symbol] = candidate
            return candidate
        }
        if let request = requests[symbol] {
            return try await request.value
        }

        let session = session
        let task = Task<MetalQuote, Error> {
            guard let url = URL(string: endpoint) else { throw QuoteError.invalidResponse }
            var request = URLRequest(url: url)
            request.timeoutInterval = 15
            request.cachePolicy = .reloadIgnoringLocalCacheData
            let (data, response) = try await session.data(for: request)
            guard let response = response as? HTTPURLResponse else {
                throw QuoteError.invalidResponse
            }
            return try Self.parse(data: data, response: response, metal: metal, now: now)
        }
        requests[symbol] = task
        defer { requests[symbol] = nil }
        let quote = try await task.value
        quotes[symbol] = quote
        return quote
    }

    nonisolated static func parse(
        data: Data,
        response: HTTPURLResponse,
        metal: PreciousMetal,
        now: Date
    ) throws -> MetalQuote {
        guard (200..<300).contains(response.statusCode) else {
            throw QuoteError.serverStatus(response.statusCode)
        }
        guard let payload = Self.quotePayload(data: data, metal: metal),
              let marketDate = Self.marketDate(payload.updatedAt, now: now) else {
            throw QuoteError.invalidQuote
        }
        return MetalQuote(
            metal: metal,
            usdPricePerTroyOunce: payload.price,
            marketDate: marketDate,
            fetchedAt: now,
            nextRefreshAt: now.addingTimeInterval(Self.minimumRefreshInterval(response))
        )
    }

    private struct ParsedQuotePayload {
        let price: Decimal
        let updatedAt: String
    }

    nonisolated private static func quotePayload(data: Data, metal: PreciousMetal) -> ParsedQuotePayload? {
        guard let expectedSymbol = LedgerMetalQuotes.shared.symbolForMetal(metal: metal.rawValue) else { return nil }
        guard let json = String(data: data, encoding: .utf8),
              let payload = LedgerMetalQuotes.shared.parseResponse(json: json, expectedSymbol: expectedSymbol),
              payload.currency == "USD", payload.symbol == expectedSymbol,
              let updatedAt = payload.updatedAt ?? payload.timestamp,
              let price = Decimal(string: payload.usdPricePerTroyOunceText, locale: Locale(identifier: "en_US_POSIX")),
              !price.isNaN, price > 0, price < 1_000_000 else { return nil }
        return ParsedQuotePayload(price: price, updatedAt: updatedAt)
    }

    nonisolated private static func marketDate(_ raw: String, now: Date) -> Date? {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        var marketDate = formatter.date(from: raw)
        if marketDate == nil {
            formatter.formatOptions = [.withInternetDateTime]
            marketDate = formatter.date(from: raw)
        }
        guard let marketDate, marketDate <= now.addingTimeInterval(300),
              marketDate.timeIntervalSince1970 > 0 else {
            if let timestamp = Double(raw), timestamp.isFinite {
                let date = Date(timeIntervalSince1970: timestamp)
                return date <= now.addingTimeInterval(300) && date.timeIntervalSince1970 > 0 ? date : nil
            }
            return nil
        }
        return marketDate
    }

    nonisolated private static func minimumRefreshInterval(_ response: HTTPURLResponse) -> TimeInterval {
        let cacheSeconds = response.value(forHTTPHeaderField: "Cache-Control")?
            .split(separator: ",")
            .compactMap { directive -> TimeInterval? in
                let parts = directive.trimmingCharacters(in: .whitespaces).split(separator: "=", maxSplits: 1)
                guard parts.count == 2, parts[0].lowercased() == "max-age" else { return nil }
                return TimeInterval(parts[1].trimmingCharacters(in: CharacterSet(charactersIn: "\" ")))
            }.first
        return max(30, cacheSeconds.flatMap { $0.isFinite && $0 >= 0 ? $0 : nil } ?? 30)
    }
}
