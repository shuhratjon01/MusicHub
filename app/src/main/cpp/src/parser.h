#pragma once
#include <string>
#include <vector>

#include "nlohmann/json.hpp"

namespace nb {

using json = nlohmann::ordered_json;  // сохраняет порядок ключей как в ответе сервера

struct Track {
    std::string id, title, artist, album, thumb;
    int duration = 0;  // секунды
};

struct Shelf {
    std::string title;
    std::vector<Track> tracks;
};

struct SearchPage {
    std::vector<Track> tracks;
    std::string continuation;  // уже URL-кодированный токен или пусто
};

SearchPage parseSearch(const json& root);
std::vector<Shelf> parseHome(const json& root);

json toJson(const Track& t);
json toJson(const SearchPage& p);
json toJson(const std::vector<Shelf>& shelves);

// Диагностика: путь до первого videoId и число найденных videoId
std::string videoIdDiagnostics(const json& root);

// Вспомогательное для innertube
const json* jpath(const json& j, const std::string& path);
std::string jstr(const json& j, const std::string& path);

}  // namespace nb
