// 删掉的现算整句不再排第一（sentence_block.h）。No librime: g++ -std=c++17 -I.. sentence_block_test.cc && ./a.out
// The menu loop below is the one SentenceBlockTranslation (candidate_pins.cc) runs over Rime's candidates.
#include "../sentence_block.h"
#include <cstdio>
#include <string>
#include <vector>

using namespace cyime::sentence_block;

struct Item { std::string text; bool sentence; };

static std::vector<std::string> Menu(const std::vector<Item>& source, const std::set<std::string>& blocked) {
  std::vector<bool> flags;
  std::size_t others = 0, next = 0;
  while (others < kKeep && next < source.size()) {
    const auto& item = source[next++];
    const bool hit = item.sentence && blocked.count(item.text);
    if (!hit) ++others;
    flags.push_back(hit);
  }
  std::vector<std::string> shown;
  for (const auto index : Demote(flags)) shown.push_back(source[index].text);
  for (; next < source.size(); ++next) shown.push_back(source[next].text);
  return shown;
}

static int failures = 0;
static void Expect(bool ok, const char* what) {
  if (!ok) { std::printf("FAIL: %s\n", what); ++failures; }
}

int main() {
  const auto parsed = Parse("# comment\nni'hao\t你好吗\r\nnihao\t拟好\n\nbad line\n\tempty code\nx\t\nab\tc\td\n");
  Expect(parsed.size() == 1 && parsed.at("nihao").size() == 2, "delimiters normalized, bad lines skipped");
  Expect(NormalizeCode("ni hao'ma") == "nihaoma", "spaces and quotes dropped");

  const std::set<std::string> blocked{"错句"};
  std::vector<Item> many{{"错句", true}, {"a", false}, {"b", false}, {"c", false}, {"d", false}, {"e", false},
                         {"f", false}, {"g", false}};
  auto shown = Menu(many, blocked);
  Expect(shown.size() == 8 && shown[0] == "a" && shown[6] == "错句" && shown[7] == "g", "goes to place 7");

  std::vector<Item> few{{"错句", true}, {"a", false}, {"b", false}};
  shown = Menu(few, blocked);
  Expect(shown == std::vector<std::string>({"a", "b", "错句"}), "fewer than six: last");

  std::vector<Item> word{{"错句", false}, {"a", false}};
  shown = Menu(word, blocked);
  Expect(shown[0] == "错句", "a dictionary word with the same text stays");

  std::vector<Item> late{{"a", false}, {"b", false}, {"c", false}, {"d", false}, {"e", false}, {"f", false},
                         {"错句", true}};
  shown = Menu(late, blocked);
  Expect(shown[6] == "错句", "already below place 6: unchanged");

  if (failures) return 1;
  std::printf("sentence_block_test: all passed\n");
  return 0;
}
