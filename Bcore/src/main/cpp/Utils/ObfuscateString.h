#pragma once

#include <cstddef>
#include <cstdint>

namespace swift_sec {

template <std::size_t N, uint8_t Key, uint8_t Step>
class ObfuscatedString {
public:
    constexpr ObfuscatedString(const char (&str)[N]) : data_{} {
        for (std::size_t i = 0; i < N; ++i) {
            data_[i] = static_cast<uint8_t>(str[i]) ^
                       static_cast<uint8_t>(Key + static_cast<uint8_t>(i * Step));
        }
    }

    class ScopedPlain {
    public:
        explicit ScopedPlain(const ObfuscatedString& owner) {
            for (std::size_t i = 0; i < N; ++i) {
                buf_[i] = static_cast<char>(
                    owner.data_[i] ^
                    static_cast<uint8_t>(Key + static_cast<uint8_t>(i * Step)));
            }
            buf_[N - 1] = '\0';
        }

        ~ScopedPlain() {
            volatile char* p = buf_;
            for (std::size_t i = 0; i < N; ++i) {
                p[i] = '\0';
            }
        }

        ScopedPlain(const ScopedPlain&) = delete;
        ScopedPlain& operator=(const ScopedPlain&) = delete;

        const char* c_str() const { return buf_; }
        operator const char*() const { return buf_; }

    private:
        char buf_[N]{};
    };

    ScopedPlain decode() const { return ScopedPlain(*this); }

private:
    uint8_t data_[N];
};

template <uint8_t Key, uint8_t Step, std::size_t N>
constexpr ObfuscatedString<N, Key, Step> MakeObf(const char (&str)[N]) {
    return ObfuscatedString<N, Key, Step>(str);
}

}  // namespace swift_sec

#define SWIFT_OBF_KEY(str, key, step)                                          \
    ([]() -> decltype(swift_sec::MakeObf<(key), (step)>(str).decode()) {       \
        static constexpr auto kEnc = swift_sec::MakeObf<(key), (step)>(str);   \
        return kEnc.decode();                                                  \
    }())

#define SWIFT_OBF(str)                                                         \
    SWIFT_OBF_KEY(str,                                                         \
                  static_cast<uint8_t>(((__LINE__ * 37U) ^ 0x5AU) | 1U),       \
                  static_cast<uint8_t>(((__LINE__ * 13U) ^ 0x1DU) | 1U))
