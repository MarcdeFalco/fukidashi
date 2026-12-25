"""Fréquence des mots courants de JMdict qui ont un homophone courant (普通 / 不通), lue par WordFrequency.

Sortie (TSV) : identifiant JMdict, fréquence en centibels sous 1 (plus petit = plus courant), d'après
wordfreq (sous-titres, web, livres…). Un kanji lu autrement d'habitude (上 : うえ, ici かみ) est pénalisé :
sa fréquence est surtout celle de l'autre mot.
Usage : pip install wordfreq janome
        python export/export_frequency.py export/out/dictionary.db \\
            android/core/src/main/resources/dev/marc/japanesehelper/core/text/frequency.tsv
"""
import json
import sqlite3
import sys
from collections import Counter

from janome.tokenizer import Tokenizer
from wordfreq import get_frequency_list

OTHER_READING = 200


def hiragana(text: str) -> str:
    return "".join(chr(ord(c) - 0x60) if "ァ" <= c <= "ヶ" else c for c in text)


def main(database: str, output: str) -> None:
    levels = {word: level for level, words in enumerate(get_frequency_list("ja", wordlist="large")[1:]) for word in words}
    tokenizer = Tokenizer()
    entries = []
    for id_, kanji, kana in sqlite3.connect(database).execute("SELECT id, kanji, kana FROM entry WHERE common = 1 ORDER BY id"):
        written = [text for text, is_common in json.loads(kanji) if is_common]
        read = [hiragana(text) for text, is_common in json.loads(kana) if is_common]
        entries.append((id_, written, read))
    readings = Counter(r for _, _, read in entries for r in set(read))

    def level(word: str, read: list[str]) -> int | None:
        if word not in levels:
            return None
        tokens = list(tokenizer.tokenize(word))
        usual = hiragana("".join(t.reading for t in tokens))
        return levels[word] + (OTHER_READING if "*" not in usual and usual not in read else 0)

    with open(output, "w", encoding="utf-8") as out:
        for id_, written, read in entries:
            if any(readings[r] > 1 for r in read):
                found = [v for v in (level(w, read) for w in written) if v is not None]
                if found:
                    print(id_, min(found), sep="\t", file=out)


if __name__ == "__main__":
    main(*sys.argv[1:])
