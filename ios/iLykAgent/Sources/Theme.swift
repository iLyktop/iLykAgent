import SwiftUI
import UIKit

extension View {
    func dismissKeyboard() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
    }
}

struct IlykPalette {
    let bg: Color
    let surface: Color
    let surfaceVariant: Color
    let accent: Color
    let accentSoft: Color
    let userBubble: Color
    let assistantBubble: Color
    let border: Color
    let textPrimary: Color
    let textSecondary: Color
    let textMuted: Color
    let ok: Color
    let okSoft: Color
    let warn: Color
    let danger: Color
    let codeBg: Color
    let codeHeader: Color
    let codeText: Color
    let thinkBg: Color
    let isDark: Bool

    static let light = IlykPalette(
        bg: Color(hex: 0xFAF7F8),
        surface: Color(hex: 0xFFFFFF),
        surfaceVariant: Color(hex: 0xF3ECEE),
        accent: Color(hex: 0xB83B4E),
        accentSoft: Color(hex: 0xFBECF0),
        userBubble: Color(hex: 0xF5DFE4),
        assistantBubble: Color(hex: 0xFFFFFF),
        border: Color(hex: 0xEBE0E3),
        textPrimary: Color(hex: 0x1C1719),
        textSecondary: Color(hex: 0x564C50),
        textMuted: Color(hex: 0x8C7E83),
        ok: Color(hex: 0x1E8E5A),
        okSoft: Color(hex: 0xE7F6EE),
        warn: Color(hex: 0xD97706),
        danger: Color(hex: 0xC93434),
        codeBg: Color(hex: 0x1A191F),
        codeHeader: Color(hex: 0x282630),
        codeText: Color(hex: 0xEDEAF2),
        thinkBg: Color(hex: 0xF9F2F4),
        isDark: false
    )

    static let dark = IlykPalette(
        bg: Color(hex: 0x111012),
        surface: Color(hex: 0x1B191D),
        surfaceVariant: Color(hex: 0x262228),
        accent: Color(hex: 0xE86F7E),
        accentSoft: Color(hex: 0x361F25),
        userBubble: Color(hex: 0x392128),
        assistantBubble: Color(hex: 0x1C191F),
        border: Color(hex: 0x2E2931),
        textPrimary: Color(hex: 0xF2ECEE),
        textSecondary: Color(hex: 0xC2B7BC),
        textMuted: Color(hex: 0x8D8086),
        ok: Color(hex: 0x4ADE80),
        okSoft: Color(hex: 0x143322),
        warn: Color(hex: 0xFBBF24),
        danger: Color(hex: 0xEF6C6C),
        codeBg: Color(hex: 0x0E0D11),
        codeHeader: Color(hex: 0x1E1B24),
        codeText: Color(hex: 0xE8E4EE),
        thinkBg: Color(hex: 0x171419),
        isDark: true
    )

    static func resolve(mode: String, systemScheme: ColorScheme) -> IlykPalette {
        switch mode {
        case "dark": return .dark
        case "light": return .light
        default: return systemScheme == .dark ? .dark : .light
        }
    }
}

private struct IlykPaletteKey: EnvironmentKey {
    static let defaultValue: IlykPalette = .light
}

extension EnvironmentValues {
    var ilykPalette: IlykPalette {
        get { self[IlykPaletteKey.self] }
        set { self[IlykPaletteKey.self] = newValue }
    }
}

extension Color {
    init(hex: UInt32, opacity: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: opacity)
    }
}
