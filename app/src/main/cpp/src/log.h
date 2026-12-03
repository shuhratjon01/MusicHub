#pragma once
#include <string>

namespace nb {

// Кольцевой журнал событий (C++ и Kotlin пишут в один буфер), читается из экрана «Журнал»
class Log {
public:
    static void i(const std::string& msg) { add('I', msg); }
    static void w(const std::string& msg) { add('W', msg); }
    static void e(const std::string& msg) { add('E', msg); }
    static void add(char level, const std::string& msg);
    static std::string dump();
    static void clear();
};

}  // namespace nb
