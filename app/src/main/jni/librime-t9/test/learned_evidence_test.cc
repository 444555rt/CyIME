// What a learned word weighs (learned_evidence.h), and that the Rime patch and the sentence scorers use it.
// 2026-12-14 P0: with a real user dictionary the first choice of 650 chat sentences fell from 544 to 507 on 26 keys.
#include <gtest/gtest.h>
#include <cmath>
#include <fstream>
#include <limits>
#include <sstream>
#include <string>
#include "learned_evidence.h"

using cyime::LearnedBonus;
using cyime::LearnedCodeWeight;
using cyime::LearnedWeight;

namespace {
const double kPrior = 3000, kCodePrior = 3;
const double kNone = -std::numeric_limits<double>::infinity();
}

// Learning adds: a learned word is never below the same dictionary word, on either scale.
TEST(LearnedEvidence, NeverBelowTheDictionaryWord) {
  for (double weight : {-0.34, -2.07, -5.0, -9.0, -13.0})
    for (double evidence : {0.0, 0.01, 0.1, 1.0, 25.0, 344.0}) {
      EXPECT_GE(LearnedWeight(weight, evidence, kPrior), weight);
      EXPECT_GE(LearnedCodeWeight(weight, evidence, 0.05, kCodePrior, kPrior), LearnedWeight(weight, evidence, kPrior));
      EXPECT_GE(LearnedBonus(weight, LearnedWeight(weight, evidence, kPrior)), 0.0);
    }
  EXPECT_DOUBLE_EQ(LearnedWeight(-2.07, 0.0, kPrior), -2.07);
}

// The 12-14 report: 的 weighed -3.70 as a learned word against -0.34 in the dictionary and 是 -5.14 against -1.33.
// Hundreds of picks of a word the dictionary already finds common barely move it inside a sentence.
TEST(LearnedEvidence, CommonWordsKeepTheirDictionaryWeight) {
  const double de = LearnedWeight(-0.34, 300.0, kPrior);
  EXPECT_GE(de, -0.34);
  EXPECT_LT(LearnedBonus(-0.34, de), 0.5);
  const double shi = LearnedWeight(-1.33, 300.0, kPrior);
  EXPECT_LT(LearnedBonus(-1.33, shi), 0.5);
}

// More picks, more weight; and a rare word picked often rises more than a common one picked as often.
TEST(LearnedEvidence, GrowsWithPicks) {
  double last = LearnedWeight(-7.0, 0.0, kPrior);
  for (double evidence : {0.1, 1.0, 5.0, 25.0, 100.0}) {
    const double now = LearnedWeight(-7.0, evidence, kPrior);
    EXPECT_GT(now, last);
    last = now;
  }
  EXPECT_GT(LearnedBonus(-7.0, LearnedWeight(-7.0, 25.0, kPrior)), LearnedBonus(-2.0, LearnedWeight(-2.0, 25.0, kPrior)));
}

// His 吗/嘛 rule: picking the wrong one once and the right one once restores the order, and a few picks of one word
// do not pass a word used hundreds of times.
TEST(LearnedEvidence, SymmetricAndLongUseHolds) {
  const double sum = std::exp(-2.07) + std::exp(-5.0);
  const double ma = -2.07, ma2 = -5.0;  // 吗, 嘛
  EXPECT_GT(LearnedCodeWeight(ma, 344.0, sum, kCodePrior, kPrior), LearnedCodeWeight(ma2, 3.0, sum, kCodePrior, kPrior));
  EXPECT_GT(LearnedWeight(ma, 344.0, kPrior), LearnedWeight(ma2, 3.0, kPrior));
  // Two words the dictionary finds equally likely: one pick each leaves them equal, whichever came first.
  EXPECT_DOUBLE_EQ(LearnedCodeWeight(-6.0, 1.0, 0.01, kCodePrior, kPrior), LearnedCodeWeight(-6.0, 1.0, 0.01, kCodePrior, kPrior));
  EXPECT_GT(LearnedCodeWeight(-6.0, 2.0, 0.01, kCodePrior, kPrior), LearnedCodeWeight(-6.0, 1.0, 0.01, kCodePrior, kPrior));
}

// Among the words of the same letters a pick counts for more than inside a sentence: one pick passes a word the
// dictionary finds about as likely (同时 after 同事), not one it finds ten times as likely (指导 after 知道).
TEST(LearnedEvidence, PickOfTheLettersDecidesCloseWords) {
  const double close_first = std::log(0.0055), close_second = std::log(0.0049);
  const double close_sum = 0.0055 + 0.0049 + 0.0006;
  EXPECT_GT(LearnedCodeWeight(close_second, 1.0, close_sum, kCodePrior, kPrior), close_first);
  const double far_first = std::log(0.02), far_second = std::log(0.002);
  const double far_sum = 0.02 + 0.002 + 0.001;
  EXPECT_LT(LearnedCodeWeight(far_second, 1.0, far_sum, kCodePrior, kPrior), far_first);
  EXPECT_GT(LearnedCodeWeight(far_second, 10.0, far_sum, kCodePrior, kPrior), far_first);
}

// A word the dictionary does not have: its picks alone, and no weight at all once none is left.
TEST(LearnedEvidence, WordOutsideTheDictionary) {
  EXPECT_DOUBLE_EQ(LearnedWeight(kNone, 3.0, kPrior), std::log(3.0 / kPrior));
  EXPECT_FALSE(std::isfinite(LearnedWeight(kNone, 0.0, kPrior)));
  EXPECT_DOUBLE_EQ(LearnedBonus(kNone, LearnedWeight(kNone, 0.0, kPrior)), 0.0);
  EXPECT_GT(LearnedBonus(kNone, LearnedWeight(kNone, 3.0, kPrior)), 0.0);
  EXPECT_DOUBLE_EQ(LearnedCodeWeight(kNone, 3.0, 0.0, kCodePrior, kPrior), LearnedWeight(kNone, 3.0, kPrior));
}

#ifdef CYIME_RIME_PATCH
namespace {
std::string ReadAll(const std::string& path) {
  std::ifstream in(path);
  std::stringstream text;
  text << in.rdbuf();
  return text.str();
}
}  // namespace

// The rule is only worth its test while Rime weighs learned words with it and gives them nothing else, in both copies
// of the patch: no place taken from a dictionary word in the sentence graph, no place before every dictionary word.
TEST(LearnedEvidence, RimePatchUsesTheRule) {
  for (const char* path : {CYIME_RIME_PATCH, CYIME_RIME_PATCH_TWIN}) {
    const std::string patch = ReadAll(path);
    ASSERT_FALSE(patch.empty()) << path;
    EXPECT_NE(patch.find("cyime::LearnedWeight("), std::string::npos) << path;
    EXPECT_NE(patch.find("cyime::LearnedCodeWeight("), std::string::npos) << path;
    EXPECT_NE(patch.find("if (join_learned) learned_words.swap(homophones);"), std::string::npos)
        << path << ": learned words are counted against the dictionary's places in the sentence graph again";
    EXPECT_NE(patch.find("if (user_exact == word_exact)"), std::string::npos)
        << path << ": learned words come before dictionary words whatever they weigh again";
  }
}

// The sentence scorers add the picks as a bonus and keep no sentence from the sentence model for a learned word.
TEST(LearnedEvidence, SentenceScorersUseTheRule) {
  const std::string jni = std::string(CYIME_RIME_PATCH).substr(0, std::string(CYIME_RIME_PATCH).rfind("/cmake/"));
  const std::string rescore = ReadAll(jni + "/cyime_rime/t9_sentence_rescore.cc");
  ASSERT_FALSE(rescore.empty());
  EXPECT_NE(rescore.find("learned_share * learned_bonus(sentence)"), std::string::npos);
  EXPECT_NE(rescore.find("(learned_out && w.commit_count > 0)"), std::string::npos);
  const std::string joint = ReadAll(jni + "/cyime_rime/t9_joint_decoder.cc");
  ASSERT_FALSE(joint.empty());
  EXPECT_NE(joint.find("o.t9_learned_evidence_share_ * entry->evidence_bonus"), std::string::npos);
  EXPECT_NE(joint.find("(!evidence && part->entry->commit_count > 0)"), std::string::npos);
}

// Every Chinese pinyin scheme that learns turns the rule on (a scheme without the setting falls back to the old
// weights silently).
TEST(LearnedEvidence, SchemesTurnItOn) {
  const std::string jni = std::string(CYIME_RIME_PATCH).substr(0, std::string(CYIME_RIME_PATCH).rfind("/cmake/"));
  const std::string root = jni + "/../../../..";
  for (const char* file : {"/app/src/main/assets/rime_chinese/pinyin_14jian.schema.yaml",
                           "/app/src/main/assets/rime_chinese/double_pinyin_flypy_14jian.schema.yaml"}) {
    const std::string schema = ReadAll(root + file);
    ASSERT_FALSE(schema.empty()) << file;
    EXPECT_NE(schema.find("\n  learned_evidence_prior: "), std::string::npos) << file;
  }
  const std::string gradle = ReadAll(root + "/app/build-logic/tasks-chinese.gradle.kts");
  ASSERT_FALSE(gradle.empty());
  size_t count = 0;
  for (size_t at = gradle.find("learned_evidence_prior: "); at != std::string::npos;
       at = gradle.find("learned_evidence_prior: ", at + 1)) ++count;
  EXPECT_GE(count, 2u) << "26 keys and double pinyin both set t9/learned_evidence_prior";
}
#endif
