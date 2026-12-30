#pragma once

#include <cstdint>

// In-process ELF symbol resolution.
//
// Replaces DobbySymbolResolver for this target. Dobby's resolver cannot be used
// here and does not fail safely: when it cannot find a module by name it falls
// back to iterating every mapped file, mmap'ing each one and parsing it as an
// ELF with no magic check. This game ships with extractNativeLibs="false", so
// libyoyo.so is mapped straight out of base.apk and never appears in
// /proc/self/maps under its own name — which sends Dobby down exactly that path,
// where it reads a 132 MB zip's "PK\x03\x04" as an ELF header and dereferences
// the resulting garbage. That is a hard SIGSEGV inside elf_ctx_init.
//
// Everything below reads the already-mapped image in memory instead. No file is
// opened, so the packaging style is irrelevant, and identity comes from
// dl_iterate_phdr rather than from a path.

// Resolve an exported symbol from a loaded shared object.
//
// `soname_fragment` is matched as a substring of each object's link-map name, so
// "libyoyo.so" matches both a plain /path/libyoyo.so and the
// "/data/app/.../base.apk!/lib/arm64-v8a/libyoyo.so" form the linker reports for
// an uncompressed library inside an APK.
//
// Returns nullptr when the object is not loaded or the symbol is not exported.
void* NovaResolveSymbol(const char* soname_fragment, const char* symbol_name);

// Returns true when any loaded shared object matches `soname_fragment`.
bool NovaIsModuleLoaded(const char* soname_fragment);
