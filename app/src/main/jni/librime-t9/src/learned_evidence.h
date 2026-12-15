#pragma once
// CyIME (2026-12-14, P0 "学了以后越打越差"): what a learned word weighs.
//
// Before, a learned word had a weight of its own (librime's formula_p: commit share plus a recency term) that was
// never on the dictionary's scale, and three rules stood in for the comparison the two scales could not make: a
// learned word took the dictionary word's place in the sentence graph (ScriptTranslation::EnrollEntries), came before
// every dictionary word of the same letters (PrepareCandidate), and kept its sentence away from the sentence model
// (T9RescoreSentences kv_ok). With his own user dictionary the 650 public chat sentences lost 37 first choices on 26
// keys (544 -> 507): 的 weighed -3.70 as a learned word against -0.34 in the dictionary, and 是 -5.14 against -1.33.
//
// Now the picks are evidence added to the dictionary's own estimate, in the dictionary's units. evidence is the
// word's long-run use (UserDbValue::LongEvidence: each pick 1, fading by e every 4,000 commits). A pick says two
// things, and each is counted where it applies:
//
// 1. "These letters, typed alone, were this word." Among the words of the same letters the dictionary's shares are
//    worth `code_prior` commits (t9/learned_code_prior) and each pick adds one:
//      P(word | letters) = (code_prior * P_dictionary(word) / Z + evidence) / (code_prior + all evidence)
//    with Z the dictionary's sum over the words of these letters; in the dictionary's units that is
//      P(word) = P_dictionary(word) + evidence * Z / code_prior            (LearnedCodeWeight)
//    This weighs the word in the list of the words of its letters (DictEntry::weight).
// 2. "This word is used." Inside a sentence the letters are only part of the input and the words around decide, so
//    the pick counts as one use among all the user's commits, against a dictionary worth `prior` commits
//    (t9/learned_evidence_prior):
//      P(word) = P_dictionary(word) + evidence / prior                     (LearnedWeight)
//    This weighs the word in the sentence graph (DictEntry::sentence_weight).
//
// A learned word is then never below the same dictionary word, a word picked once moves a little and a word picked
// often moves a lot, picking the other word back the same number of times restores the order, and both weights are
// compared with dictionary weights like any other. Nothing else is given to a learned word.
//
// Nine keys (t9_pinyin) do not set the prior yet and keep the old weights. Tried 2026-12-14 with his dictionary: in
// sentences alone the evidence changed nothing against the old user layer (650 chat sentences: fresh 485, old 483,
// evidence 483; his own later commits 73.1% -> 72.6%), and with whole words weighed per reading it was worse (two
// characters, fresh 300 of 574 new ones right, evidence 291), because the same keys spell several readings and
// LearnedCodeWeight sums one reading only. Nine keys need the sum over the words of the keys.
//
// Header only, no Rime types: unit tested in t9_test (test/learned_evidence_test.cc), which the native P0 gate runs.
#include <algorithm>
#include <cmath>
#include <limits>

namespace cyime {

// A dictionary weight this low or lower stands for "the dictionary does not know the word" when a bonus is taken
// (ln 1e-6, a count of 100 in 1e8: the level under which t9_sentence_rescore.cc does not trust a dictionary word).
constexpr double kUnknownWordWeight = -13.815510557964274;

// ln(exp(dictionary_weight) + user), never below dictionary_weight (not even by rounding).
inline double AddEvidence(double dictionary_weight, double user) {
  if (!(user > 0)) return dictionary_weight;
  if (!std::isfinite(dictionary_weight)) return std::log(user);
  const double ratio = user * std::exp(-dictionary_weight);
  return std::isfinite(ratio) ? dictionary_weight + std::log1p(ratio) : std::log(user);
}

// ln P(word) with the evidence added (2. above). `dictionary_weight` is the dictionary's ln P (not finite: not a
// dictionary word, and without a pick the result is not finite either), `evidence` >= 0, `prior_commits` > 0.
inline double LearnedWeight(double dictionary_weight, double evidence, double prior_commits) {
  return AddEvidence(dictionary_weight, std::max(0.0, evidence) / prior_commits);
}

// ln P(word) among the words of its letters (1. above). `code_sum` is the dictionary's summed P over the words of the
// same letters (0: it has none), `code_prior` > 0. Never below LearnedWeight: a pick of the letters is also a use.
inline double LearnedCodeWeight(double dictionary_weight, double evidence, double code_sum, double code_prior,
                                double prior_commits) {
  const double per_pick = std::max(code_sum > 0 ? code_sum / code_prior : 0.0, 1.0 / prior_commits);
  return AddEvidence(dictionary_weight, std::max(0.0, evidence) * per_pick);
}

// How much the evidence raised the word over what the dictionary alone gave it (>= 0, ln units): the share of the
// learned weight a scorer that has its own estimate of the word (the word model) adds on top of that estimate.
inline double LearnedBonus(double dictionary_weight, double learned_weight) {
  const double base = std::isfinite(dictionary_weight) ? std::max(dictionary_weight, kUnknownWordWeight)
                                                        : kUnknownWordWeight;
  return std::isfinite(learned_weight) ? std::max(0.0, learned_weight - base) : 0.0;
}

}  // namespace cyime
