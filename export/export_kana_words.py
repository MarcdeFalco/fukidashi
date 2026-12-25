"""Mots courants de JMdict et leurs lectures, pour l'index des mots en hiragana (`:core:kanaIndex`).

Sortie (TSV) : forme en kanji, lecture, rang de fréquence de son kanji le plus rare (journaux, KANJIDIC).
Usage : python export/export_kana_words.py export/out/dictionary.db kana_words.tsv
"""
import json
import sqlite3
import sys

UNRANKED = 2501  # KANJIDIC classe les 2 500 kanji les plus fréquents


def common(forms: str) -> list[str]:
    return [text for text, is_common in json.loads(forms) if is_common]


def main(database: str, output: str) -> None:
    db = sqlite3.connect(database)
    ranks = dict(db.execute("SELECT literal, freq FROM kanji WHERE freq IS NOT NULL"))
    with open(output, "w", encoding="utf-8") as out:
        for kanji, kana in db.execute("SELECT kanji, kana FROM entry WHERE common = 1 AND kanji <> '[]' ORDER BY id"):
            for word in common(kanji):
                rank = max((ranks.get(c, UNRANKED) for c in word if "\u4e00" <= c <= "\u9fff"), default=0)
                for reading in common(kana):
                    print(word, reading, rank, sep="\t", file=out)


if __name__ == "__main__":
    main(*sys.argv[1:])
