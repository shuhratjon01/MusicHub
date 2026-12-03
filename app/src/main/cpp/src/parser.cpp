#include "parser.h"

#include <cctype>
#include <cstdlib>
#include <set>

namespace nb {
namespace {

const char* const kSep = " \xE2\x80\xA2 ";  // " • "

std::vector<std::string> split(const std::string& s, char d) {
    std::vector<std::string> out;
    std::string cur;
    for (char c : s) {
        if (c == d) {
            out.push_back(cur);
            cur.clear();
        } else {
            cur.push_back(c);
        }
    }
    out.push_back(cur);
    return out;
}

bool isDigits(const std::string& s) {
    if (s.empty()) return false;
    for (char c : s)
        if (!std::isdigit(static_cast<unsigned char>(c))) return false;
    return true;
}

// "3:45" -> 225, "1:02:03" -> 3723, иначе 0
int parseDuration(const std::string& s) {
    auto parts = split(s, ':');
    if (parts.size() < 2 || parts.size() > 3) return 0;
    int total = 0;
    for (const auto& p : parts) {
        if (!isDigits(p) || p.size() > 2) return 0;
        total = total * 60 + std::atoi(p.c_str());
    }
    return total;
}

void collectByKey(const json& j, const char* key, std::vector<const json*>& out, int depth = 0) {
    if (depth > 120) return;
    if (j.is_object()) {
        for (auto it = j.begin(); it != j.end(); ++it) {
            if (it.key() == key) {
                out.push_back(&it.value());  // внутрь найденного не заходим
            } else {
                collectByKey(it.value(), key, out, depth + 1);
            }
        }
    } else if (j.is_array()) {
        for (const auto& e : j) collectByKey(e, key, out, depth + 1);
    }
}

const json* findFirstKey(const json& j, const char* key, int depth = 0) {
    if (depth > 120) return nullptr;
    if (j.is_object()) {
        auto it = j.find(key);
        if (it != j.end()) return &*it;
        for (auto i = j.begin(); i != j.end(); ++i) {
            if (const json* r = findFirstKey(i.value(), key, depth + 1)) return r;
        }
    } else if (j.is_array()) {
        for (const auto& e : j) {
            if (const json* r = findFirstKey(e, key, depth + 1)) return r;
        }
    }
    return nullptr;
}

std::string lastThumb(const json* thumbs) {
    if (!thumbs || !thumbs->is_array() || thumbs->empty()) return "";
    return jstr(thumbs->back(), "url");
}

std::string pageTypeOf(const json& run) {
    return jstr(run,
                "navigationEndpoint/browseEndpoint/browseEndpointContextSupportedConfigs/"
                "browseEndpointContextMusicConfig/pageType");
}

// Разбор строки «Исполнитель • Альбом • 3:45» по структуре навигации (не зависит от языка)
void extractMeta(const json* runs, Track& t, bool skipFirstGroupInFallback) {
    if (!runs || !runs->is_array()) return;
    std::vector<std::string> artists, groups;
    std::string album, cur;
    for (const auto& run : *runs) {
        std::string text = jstr(run, "text");
        if (text == kSep) {
            groups.push_back(cur);
            cur.clear();
            continue;
        }
        cur += text;
        std::string pt = pageTypeOf(run);
        if (pt == "MUSIC_PAGE_TYPE_ARTIST" || pt == "MUSIC_PAGE_TYPE_USER_CHANNEL") {
            artists.push_back(text);
        } else if (pt == "MUSIC_PAGE_TYPE_ALBUM") {
            album = text;
        }
    }
    groups.push_back(cur);

    for (auto it = groups.rbegin(); it != groups.rend(); ++it) {
        int d = parseDuration(*it);
        if (d > 0) {
            t.duration = d;
            break;
        }
    }
    if (!artists.empty()) {
        for (size_t i = 0; i < artists.size(); ++i) {
            if (i) t.artist += ", ";
            t.artist += artists[i];
        }
    } else if (!groups.empty()) {
        size_t idx = (skipFirstGroupInFallback && groups.size() > 1) ? 1 : 0;
        if (parseDuration(groups[idx]) == 0) t.artist = groups[idx];
    }
    t.album = album;
}

bool parseListItem(const json& r, Track& t) {
    t.id = jstr(r, "playlistItemData/videoId");
    if (t.id.empty()) {
        t.id = jstr(r,
                    "overlay/musicItemThumbnailOverlayRenderer/content/musicPlayButtonRenderer/"
                    "playNavigationEndpoint/watchEndpoint/videoId");
    }
    if (t.id.empty()) return false;

    const json* cols = jpath(r, "flexColumns");
    if (!cols || !cols->is_array() || cols->empty()) return false;
    t.title = jstr((*cols)[0], "musicResponsiveListItemFlexColumnRenderer/text/runs/0/text");
    if (t.title.empty()) return false;
    if (cols->size() > 1) {
        extractMeta(jpath((*cols)[1], "musicResponsiveListItemFlexColumnRenderer/text/runs"), t, false);
    }
    t.thumb = lastThumb(jpath(r, "thumbnail/musicThumbnailRenderer/thumbnail/thumbnails"));
    return true;
}

bool parseTwoRow(const json& r, Track& t) {
    t.id = jstr(r, "navigationEndpoint/watchEndpoint/videoId");
    if (t.id.empty()) return false;
    t.title = jstr(r, "title/runs/0/text");
    if (t.title.empty()) return false;
    extractMeta(jpath(r, "subtitle/runs"), t, true);
    t.thumb = lastThumb(jpath(r, "thumbnailRenderer/musicThumbnailRenderer/thumbnail/thumbnails"));
    return true;
}

std::string urlEncodeToken(const std::string& tok) {
    if (tok.find('%') != std::string::npos) return tok;  // уже закодирован
    static const char* hex = "0123456789ABCDEF";
    std::string out;
    for (unsigned char c : tok) {
        if (std::isalnum(c) || c == '-' || c == '_' || c == '.' || c == '~') {
            out.push_back(static_cast<char>(c));
        } else {
            out.push_back('%');
            out.push_back(hex[c >> 4]);
            out.push_back(hex[c & 15]);
        }
    }
    return out;
}

// ---------- запасной «структурно-независимый» разбор ----------

void collectIds(const json& j, std::set<std::string>& out, int depth = 0) {
    if (depth > 120) return;
    if (j.is_object()) {
        for (auto it = j.begin(); it != j.end(); ++it) {
            if (it.key() == "videoId" && it.value().is_string()) {
                out.insert(it.value().get<std::string>());
            } else {
                collectIds(it.value(), out, depth + 1);
            }
        }
    } else if (j.is_array()) {
        for (const auto& e : j) collectIds(e, out, depth + 1);
    }
}

// Ищет самые верхние объекты, внутри которых ровно один videoId, а в родителе их несколько
void findItems(const json& j, size_t parentCount, std::vector<const json*>& out, int depth = 0) {
    if (depth > 120 || !(j.is_object() || j.is_array())) return;
    std::set<std::string> ids;
    collectIds(j, ids);
    if (ids.empty()) return;
    if (j.is_object()) {
        if (ids.size() == 1 && parentCount > 1) {
            out.push_back(&j);
            return;
        }
        for (auto it = j.begin(); it != j.end(); ++it) findItems(it.value(), ids.size(), out, depth + 1);
    } else {
        for (const auto& e : j) findItems(e, parentCount, out, depth + 1);
    }
}

void collectRunArrays(const json& j, std::vector<const json*>& out, int depth = 0) {
    if (depth > 60) return;
    if (j.is_object()) {
        for (auto it = j.begin(); it != j.end(); ++it) {
            if (it.key() == "runs" && it.value().is_array()) {
                out.push_back(&it.value());
            } else {
                collectRunArrays(it.value(), out, depth + 1);
            }
        }
    } else if (j.is_array()) {
        for (const auto& e : j) collectRunArrays(e, out, depth + 1);
    }
}

void collectImageUrls(const json& j, std::vector<std::string>& out, int depth = 0) {
    if (depth > 60) return;
    if (j.is_object()) {
        for (auto it = j.begin(); it != j.end(); ++it) {
            if (it.key() == "url" && it.value().is_string()) {
                std::string u = it.value().get<std::string>();
                if (u.find("googleusercontent") != std::string::npos || u.find("ggpht") != std::string::npos ||
                    u.find("ytimg") != std::string::npos) {
                    out.push_back(u);
                }
            } else {
                collectImageUrls(it.value(), out, depth + 1);
            }
        }
    } else if (j.is_array()) {
        for (const auto& e : j) collectImageUrls(e, out, depth + 1);
    }
}

bool parseGenericItem(const json& item, Track& t) {
    std::set<std::string> ids;
    collectIds(item, ids);
    if (ids.size() != 1) return false;
    t.id = *ids.begin();

    std::vector<const json*> runs;
    collectRunArrays(item, runs);
    if (!runs.empty() && !runs[0]->empty()) t.title = jstr((*runs[0])[0], "text");
    if (t.title.empty()) {
        for (const char* key : {"title", "content", "text"}) {
            const json* n = findFirstKey(item, key);
            if (n && n->is_string()) {
                t.title = n->get<std::string>();
                break;
            }
        }
    }
    if (t.title.empty()) return false;
    if (runs.size() > 1) extractMeta(runs[1], t, false);

    std::vector<std::string> urls;
    collectImageUrls(item, urls);
    if (!urls.empty()) t.thumb = urls.back();
    return true;
}

void diagWalk(const json& j, std::string& path, std::string& result, int& count, int depth = 0) {
    if (depth > 120) return;
    if (j.is_object()) {
        for (auto it = j.begin(); it != j.end(); ++it) {
            if (it.key() == "videoId" && it.value().is_string()) {
                ++count;
                if (result.empty()) result = path + "/videoId";
            } else {
                size_t len = path.size();
                path += "/" + it.key();
                diagWalk(it.value(), path, result, count, depth + 1);
                path.resize(len);
            }
        }
    } else if (j.is_array()) {
        for (const auto& e : j) diagWalk(e, path, result, count, depth + 1);
    }
}

}  // namespace

const json* jpath(const json& j, const std::string& path) {
    const json* cur = &j;
    size_t start = 0;
    while (start <= path.size()) {
        size_t end = path.find('/', start);
        if (end == std::string::npos) end = path.size();
        std::string seg = path.substr(start, end - start);
        if (!seg.empty()) {
            if (cur->is_array()) {
                if (!isDigits(seg)) return nullptr;
                size_t i = static_cast<size_t>(std::atoll(seg.c_str()));
                if (i >= cur->size()) return nullptr;
                cur = &(*cur)[i];
            } else if (cur->is_object()) {
                auto it = cur->find(seg);
                if (it == cur->end()) return nullptr;
                cur = &*it;
            } else {
                return nullptr;
            }
        }
        if (end == path.size()) break;
        start = end + 1;
    }
    return cur;
}

std::string jstr(const json& j, const std::string& path) {
    const json* n = jpath(j, path);
    return (n && n->is_string()) ? n->get<std::string>() : std::string();
}

std::string videoIdDiagnostics(const json& root) {
    std::string path, result;
    int count = 0;
    diagWalk(root, path, result, count);
    if (result.size() > 260) result = "..." + result.substr(result.size() - 260);
    return "ids=" + std::to_string(count) + " path=" + result;
}

SearchPage parseSearch(const json& root) {
    SearchPage page;
    std::vector<const json*> items;
    collectByKey(root, "musicResponsiveListItemRenderer", items);
    std::set<std::string> seen;
    for (const json* it : items) {
        Track t;
        if (!parseListItem(*it, t)) continue;
        if (!seen.insert(t.id).second) continue;
        page.tracks.push_back(std::move(t));
    }
    if (page.tracks.empty()) {
        std::vector<const json*> generic;
        findItems(root, 2, generic);
        std::set<std::string> seenG;
        for (const json* it : generic) {
            Track t;
            if (!parseGenericItem(*it, t)) continue;
            if (!seenG.insert(t.id).second) continue;
            page.tracks.push_back(std::move(t));
        }
    }
    if (const json* n = findFirstKey(root, "nextContinuationData")) {
        std::string tok = jstr(*n, "continuation");
        if (!tok.empty()) page.continuation = urlEncodeToken(tok);
    }
    if (page.continuation.empty()) {
        if (const json* n = findFirstKey(root, "continuationCommand")) {
            std::string tok = jstr(*n, "token");
            if (!tok.empty()) page.continuation = urlEncodeToken(tok);
        }
    }
    return page;
}

std::vector<Shelf> parseHome(const json& root) {
    std::vector<Shelf> shelves;
    const json* section = findFirstKey(root, "sectionListRenderer");
    if (!section) return shelves;
    const json* contents = jpath(*section, "contents");
    if (!contents || !contents->is_array()) return shelves;

    std::set<std::string> globalSeen;
    for (const auto& c : *contents) {
        const json* carousel = jpath(c, "musicCarouselShelfRenderer");
        if (!carousel) continue;
        Shelf shelf;
        shelf.title = jstr(*carousel, "header/musicCarouselShelfBasicHeaderRenderer/title/runs/0/text");
        const json* items = jpath(*carousel, "contents");
        if (!items || !items->is_array()) continue;
        std::set<std::string> seen;
        for (const auto& it : *items) {
            Track t;
            bool ok = false;
            if (const json* r = jpath(it, "musicTwoRowItemRenderer")) {
                ok = parseTwoRow(*r, t);
            } else if (const json* r2 = jpath(it, "musicResponsiveListItemRenderer")) {
                ok = parseListItem(*r2, t);
            }
            if (ok && seen.insert(t.id).second) shelf.tracks.push_back(std::move(t));
        }
        if (!shelf.tracks.empty()) shelves.push_back(std::move(shelf));
    }
    return shelves;
}

json toJson(const Track& t) {
    return json{{"id", t.id},       {"title", t.title}, {"artist", t.artist},
                {"album", t.album}, {"duration", t.duration}, {"thumb", t.thumb}};
}

json toJson(const SearchPage& p) {
    json arr = json::array();
    for (const auto& t : p.tracks) arr.push_back(toJson(t));
    return json{{"ok", true}, {"tracks", arr}, {"continuation", p.continuation}};
}

json toJson(const std::vector<Shelf>& shelves) {
    json arr = json::array();
    for (const auto& s : shelves) {
        json tracks = json::array();
        for (const auto& t : s.tracks) tracks.push_back(toJson(t));
        arr.push_back(json{{"title", s.title}, {"tracks", tracks}});
    }
    return json{{"ok", true}, {"shelves", arr}};
}

}  // namespace nb
