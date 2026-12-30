// In-process ELF symbol resolution — see nova_elf.h for why Dobby's resolver
// cannot be used against this target.
//
// dl_iterate_phdr gives every loaded object's link-map name, load bias and
// program headers. PT_DYNAMIC leads to .dynsym / .dynstr and to whichever hash
// table the image carries. Nothing is read from disk, so it does not matter
// whether the library is a real file or a range inside base.apk.
//
// Two things here are load-bearing and were both learned from crashes:
//
//   1. On bionic, `.dynamic` is NOT rewritten in memory. The linker keeps
//      d_un.d_ptr as the file's vaddr and adds load_bias every time it reads one
//      (`strtab_ = load_bias + d->d_un.d_ptr` in soinfo::prelink_image). glibc
//      patches those entries in place, bionic does not. Using d_ptr directly
//      dereferences a vaddr as an address — SIGSEGV at 0x2088, which is what the
//      first version of this file did.
//
//   2. Every pointer derived from the image is range-checked against that
//      image's own PT_LOAD segments before being read. This callback runs for
//      every object in the process, including linker64 and whatever else is
//      mapped, and one bad d_ptr takes down the game rather than failing a
//      lookup.
//
// DT_GNU_HASH is used when present, and that is not an optimisation to skip:
// libyoyo.so is 132 MB with tens of thousands of exported symbols, so a linear
// walk of .dynsym would run strcmp over roughly 11 MB of .dynstr for every one of
// the thirteen lookups. The hash lands on a bucket in constant time.

#include "nova_elf.h"

#include <android/log.h>
#include <elf.h>
#include <link.h>

#include <cstring>

#define LOG_TAG "NovaMenu"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

// The half-open address range covered by an object's PT_LOAD segments. Any
// pointer this file is about to read must land inside it.
struct LoadRange {
    ElfW(Addr) lo = 0;
    ElfW(Addr) hi = 0;

    bool Holds(ElfW(Addr) addr, size_t size) const {
        return lo != 0 && addr >= lo && size <= static_cast<size_t>(hi - lo) &&
               addr <= hi - size;
    }

    template <typename T>
    bool Holds(const T* p, size_t count = 1) const {
        return Holds(reinterpret_cast<ElfW(Addr)>(p), sizeof(T) * count);
    }
};

LoadRange ComputeLoadRange(const ElfW(Phdr)* phdr, ElfW(Half) phnum,
                           ElfW(Addr) base) {
    LoadRange r;
    bool first = true;
    for (ElfW(Half) i = 0; i < phnum; ++i) {
        if (phdr[i].p_type != PT_LOAD) {
            continue;
        }
        const ElfW(Addr) lo = base + phdr[i].p_vaddr;
        const ElfW(Addr) hi = lo + phdr[i].p_memsz;
        if (first) {
            r.lo = lo;
            r.hi = hi;
            first = false;
        } else {
            if (lo < r.lo) r.lo = lo;
            if (hi > r.hi) r.hi = hi;
        }
    }
    return r;
}

// Turns a d_un.d_ptr into an address that is actually mapped.
//
// Tries the bionic convention (vaddr + load bias) first, then accepts an
// already-absolute value so this also works against a glibc-style image, and
// returns 0 rather than a guess when neither lands inside the object.
ElfW(Addr) ResolveDynPtr(ElfW(Addr) base, const LoadRange& range,
                         ElfW(Addr) d_ptr) {
    if (d_ptr == 0) {
        return 0;
    }
    const ElfW(Addr) biased = base + d_ptr;
    if (range.Holds(biased, 1)) {
        return biased;
    }
    if (range.Holds(d_ptr, 1)) {
        return d_ptr;
    }
    return 0;
}

struct DynInfo {
    const char* strtab = nullptr;
    const ElfW(Sym)* symtab = nullptr;
    const uint32_t* gnu_hash = nullptr;
    const uint32_t* sysv_hash = nullptr;
};

bool ReadDynamic(const ElfW(Phdr)* phdr, ElfW(Half) phnum, ElfW(Addr) base,
                 const LoadRange& range, DynInfo* out) {
    const ElfW(Dyn)* dyn = nullptr;
    size_t dyn_count = 0;
    for (ElfW(Half) i = 0; i < phnum; ++i) {
        if (phdr[i].p_type == PT_DYNAMIC) {
            const ElfW(Addr) addr = base + phdr[i].p_vaddr;
            if (!range.Holds(addr, phdr[i].p_memsz)) {
                return false;
            }
            dyn = reinterpret_cast<const ElfW(Dyn)*>(addr);
            dyn_count = phdr[i].p_memsz / sizeof(ElfW(Dyn));
            break;
        }
    }
    if (dyn == nullptr || dyn_count == 0) {
        return false;
    }

    // Bounded by p_memsz as well as by DT_NULL: a truncated or hostile .dynamic
    // must not walk past its own segment.
    for (size_t i = 0; i < dyn_count && dyn[i].d_tag != DT_NULL; ++i) {
        const ElfW(Addr) p = ResolveDynPtr(base, range, dyn[i].d_un.d_ptr);
        switch (dyn[i].d_tag) {
            case DT_STRTAB:
                out->strtab = reinterpret_cast<const char*>(p);
                break;
            case DT_SYMTAB:
                out->symtab = reinterpret_cast<const ElfW(Sym)*>(p);
                break;
            case DT_GNU_HASH:
                out->gnu_hash = reinterpret_cast<const uint32_t*>(p);
                break;
            case DT_HASH:
                out->sysv_hash = reinterpret_cast<const uint32_t*>(p);
                break;
            default:
                break;
        }
    }
    return out->strtab != nullptr && out->symtab != nullptr;
}

uint32_t GnuHash(const char* name) {
    uint32_t h = 5381;
    for (const uint8_t* p = reinterpret_cast<const uint8_t*>(name); *p; ++p) {
        h += (h << 5) + *p;
    }
    return h;
}

uint32_t SysvHash(const char* name) {
    uint32_t h = 0;
    for (const uint8_t* p = reinterpret_cast<const uint8_t*>(name); *p; ++p) {
        h = (h << 4) + *p;
        const uint32_t g = h & 0xF0000000U;
        if (g != 0) {
            h ^= g >> 24;
        }
        h &= ~g;
    }
    return h;
}

// True when sym's name is exactly `name`. Bounds the string read: st_name is an
// offset into .dynstr whose length we do not know, so the check is that the
// offset itself lands in the image.
bool SymbolNameMatches(const DynInfo& d, const LoadRange& range,
                       const ElfW(Sym)* sym, const char* name) {
    const char* s = d.strtab + sym->st_name;
    if (!range.Holds(s, 1)) {
        return false;
    }
    return std::strcmp(s, name) == 0;
}

// DT_GNU_HASH layout:
//   [0] nbuckets  [1] symoffset  [2] bloom_size  [3] bloom_shift
//   bloom_size words of bloom filter, then nbuckets buckets, then the chain.
const ElfW(Sym)* LookupGnu(const DynInfo& d, const LoadRange& range,
                           const char* name) {
    if (!range.Holds(d.gnu_hash, 4)) {
        return nullptr;
    }
    const uint32_t nbuckets = d.gnu_hash[0];
    const uint32_t symoffset = d.gnu_hash[1];
    const uint32_t bloom_size = d.gnu_hash[2];
    const uint32_t bloom_shift = d.gnu_hash[3];
    if (nbuckets == 0 || bloom_size == 0) {
        return nullptr;
    }

    const ElfW(Addr)* bloom =
        reinterpret_cast<const ElfW(Addr)*>(&d.gnu_hash[4]);
    if (!range.Holds(bloom, bloom_size)) {
        return nullptr;
    }
    const uint32_t* buckets =
        reinterpret_cast<const uint32_t*>(&bloom[bloom_size]);
    if (!range.Holds(buckets, nbuckets)) {
        return nullptr;
    }
    const uint32_t* chain = &buckets[nbuckets];

    const uint32_t hash = GnuHash(name);
    constexpr uint32_t kBits = sizeof(ElfW(Addr)) * 8;

    // Bloom filter first: it rejects a symbol the image definitely does not
    // export without touching the bucket chain at all.
    const ElfW(Addr) word = bloom[(hash / kBits) % bloom_size];
    const ElfW(Addr) mask = (ElfW(Addr){1} << (hash % kBits)) |
                            (ElfW(Addr){1} << ((hash >> bloom_shift) % kBits));
    if ((word & mask) != mask) {
        return nullptr;
    }

    uint32_t index = buckets[hash % nbuckets];
    if (index < symoffset) {
        return nullptr;
    }

    // The chain stores each symbol's hash with bit 0 as an end-of-chain marker,
    // so the comparison ignores it. There is no count for the chain, which is
    // why every step is range-checked instead.
    for (;;) {
        const uint32_t* link = &chain[index - symoffset];
        if (!range.Holds(link)) {
            return nullptr;
        }
        const uint32_t chain_hash = *link;
        if ((hash | 1U) == (chain_hash | 1U)) {
            const ElfW(Sym)* sym = &d.symtab[index];
            if (!range.Holds(sym)) {
                return nullptr;
            }
            if (SymbolNameMatches(d, range, sym, name)) {
                return sym;
            }
        }
        if (chain_hash & 1U) {
            return nullptr;
        }
        ++index;
    }
}

// DT_HASH layout: [0] nbucket  [1] nchain, then nbucket buckets, then nchain.
const ElfW(Sym)* LookupSysv(const DynInfo& d, const LoadRange& range,
                            const char* name) {
    if (!range.Holds(d.sysv_hash, 2)) {
        return nullptr;
    }
    const uint32_t nbucket = d.sysv_hash[0];
    const uint32_t nchain = d.sysv_hash[1];
    if (nbucket == 0 || nchain == 0) {
        return nullptr;
    }
    const uint32_t* buckets = &d.sysv_hash[2];
    if (!range.Holds(buckets, nbucket) ||
        !range.Holds(&buckets[nbucket], nchain)) {
        return nullptr;
    }
    const uint32_t* chain = &buckets[nbucket];

    for (uint32_t i = buckets[SysvHash(name) % nbucket]; i != STN_UNDEF;
         i = chain[i]) {
        if (i >= nchain) {
            return nullptr;  // corrupt chain; refuse rather than run off the end
        }
        const ElfW(Sym)* sym = &d.symtab[i];
        if (!range.Holds(sym)) {
            return nullptr;
        }
        if (SymbolNameMatches(d, range, sym, name)) {
            return sym;
        }
    }
    return nullptr;
}

struct Query {
    const char* soname_fragment;
    const char* symbol_name;
    void* result;
};

int Callback(struct dl_phdr_info* info, size_t /*size*/, void* data) {
    auto* q = static_cast<Query*>(data);
    if (info->dlpi_name == nullptr || info->dlpi_name[0] == '\0' ||
        info->dlpi_phdr == nullptr || info->dlpi_phnum == 0) {
        return 0;  // the main executable, or nothing to parse
    }
    // Substring, not equality: for a library mapped from inside an APK the
    // linker reports "/data/app/.../base.apk!/lib/arm64-v8a/libyoyo.so".
    if (std::strstr(info->dlpi_name, q->soname_fragment) == nullptr) {
        return 0;
    }

    const LoadRange range =
        ComputeLoadRange(info->dlpi_phdr, info->dlpi_phnum, info->dlpi_addr);
    if (range.lo == 0 || range.hi <= range.lo) {
        return 0;
    }

    DynInfo d;
    if (!ReadDynamic(info->dlpi_phdr, info->dlpi_phnum, info->dlpi_addr, range,
                     &d)) {
        return 0;
    }

    const ElfW(Sym)* sym = nullptr;
    if (d.gnu_hash != nullptr) {
        sym = LookupGnu(d, range, q->symbol_name);
    }
    if (sym == nullptr && d.sysv_hash != nullptr) {
        sym = LookupSysv(d, range, q->symbol_name);
    }
    // No linear fallback: without a hash table there is no bound on .dynsym, and
    // walking off the end of it is the crash this file replaced.

    if (sym == nullptr || sym->st_value == 0 || sym->st_shndx == SHN_UNDEF) {
        return 0;
    }

    q->result = reinterpret_cast<void*>(info->dlpi_addr + sym->st_value);
    return 1;  // stop iterating
}

int ModuleCheckCallback(struct dl_phdr_info* info, size_t /*size*/, void* data) {
    if (info->dlpi_name == nullptr || info->dlpi_name[0] == '\0') {
        return 0;
    }
    const char* fragment = static_cast<const char*>(data);
    return std::strstr(info->dlpi_name, fragment) != nullptr ? 1 : 0;
}

}  // namespace

void* NovaResolveSymbol(const char* soname_fragment, const char* symbol_name) {
    if (soname_fragment == nullptr || symbol_name == nullptr) {
        return nullptr;
    }
    Query q{soname_fragment, symbol_name, nullptr};
    dl_iterate_phdr(Callback, &q);
    return q.result;
}

bool NovaIsModuleLoaded(const char* soname_fragment) {
    if (soname_fragment == nullptr) {
        return false;
    }
    return dl_iterate_phdr(ModuleCheckCallback,
                           const_cast<char*>(soname_fragment)) != 0;
}
