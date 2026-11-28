// Farben der eigenen Fenster (Equalizer, Songtext-Editor), abgeleitet aus der in HoverBar gewählten Farbe
#pragma once
#include <windows.h>
#include <algorithm>

struct Theme {
    COLORREF bg, line, text = RGB(242, 242, 246), dim = RGB(160, 162, 176), accent = RGB(96, 165, 255);
};

inline Theme ThemeFrom(COLORREF tint) {
    double r = GetRValue(tint), g = GetGValue(tint), b = GetBValue(tint);
    double lum = 0.3 * r + 0.59 * g + 0.11 * b, f = lum > 70 ? 70 / lum : 1;  // helle Farben abdunkeln: weiße Schrift muss lesbar bleiben
    auto mix = [&](double white) {
        auto c = [&](double v) { return (int)std::min(255.0, v * f + (255 - v * f) * white); };
        return RGB(c(r), c(g), c(b));
    };
    return Theme{mix(0.06), mix(0.2)};
}
