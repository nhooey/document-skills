;; Tests for the skill's scripts/sentence_per_line.clj, with Babashka's clojure.test.
;;
;; Most cases call the program's functions on a parsed document, which needs `cmark-gfm` on PATH.
;; The end-to-end cases run the command: `$SENTENCE_PER_LINE` when set (the packaged program, in
;; `nix flake check`), else `bb` on the script.
;; Run them with `bb test`, which puts the script on the classpath.

(ns sentence-per-line-test
  (:require [babashka.fs :as fs]
            [babashka.process :as process]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [compile-sentence-break-data :as compiler]
            [sentence-per-line :as spl]))

(def script
  (str (io/file (io/resource "sentence_per_line.clj"))))

(def command
  (if-let [program (not-empty (System/getenv "SENTENCE_PER_LINE"))]
    [program]
    ["bb" script]))

(def fence "```")

(defn flagged
  "The line numbers the check flags in Markdown text, from the program's own functions."
  [text]
  (let [text (spl/blank-front-matter text)]
    (spl/flagged-lines (spl/parse-markdown text) (str/split-lines text))))

(defn fixed
  "The result of `fix-text` on Markdown text, from the program's own functions."
  [text]
  (let [document (spl/parse-markdown (spl/blank-front-matter text))]
    (spl/fix-text document text)))

;; End-to-end helpers

(def ^:dynamic *directory* nil)

(use-fixtures :each
  (fn [test]
    (let [directory (fs/create-temp-dir)]
      (try
        (binding [*directory* directory] (test))
        (finally (fs/delete-tree directory))))))

(defn write
  ([text] (write text "doc.md"))
  ([text file-name]
   (let [path (str (fs/path *directory* file-name))]
     (spit path text)
     path)))

(defn run [& args]
  (apply process/shell {:out :string :err :string :continue true} (concat command args)))

;; Pure functions

(deftest hard-break
  (is (spl/hard-break? "Label  "))
  (is (spl/hard-break? "Label\\"))
  (is (not (spl/hard-break? "Label "))))

(deftest gfm-alert-marker
  (is (every? spl/gfm-alert-marker?
              ["[!NOTE]" "[!TIP]" "[!IMPORTANT]" "[!WARNING]" "[!CAUTION]"
               "[!note]" "[!Warning]" "[!NOTE] " "  [!TIP]\t"]))
  (is (not-any? spl/gfm-alert-marker?
                ["[!UNKNOWN]" "[NOTE]" "[!]" "[!" ""
                 "[!NOTE] extra text" "[!NOTE] [other]" "`[!NOTE]`" "\\[!NOTE\\]"])))

(deftest ends-sentence
  (is (every? spl/ends-sentence?
              ["Done." "Done!" "Done?" "Done…" "Done。" "Done！" "Done？" "Done．"
               "(Done.)" "[Done.]" "**Done.**" "`done.`" "“Done.”" "‘Done.’" "«Done.»"]))
  (is (not-any? spl/ends-sentence? ["Not done" "The fix:" "then;" "**bold**" ""])))

(deftest in-ranges-lookup
  (let [ranges [[10 12] [20 20] [30 35]]]
    (is (every? #(spl/in-ranges? ranges %) [10 11 12 20 30 33 35]))
    (is (not-any? #(spl/in-ranges? ranges %) [0 9 13 19 21 29 36]))
    (is (not (spl/in-ranges? [] 10)))))

(deftest build-time-compiler
  (testing "merge-ranges sorts and coalesces adjacent and overlapping ranges"
    (is (= [[1 5] [8 8] [10 12]]
           (compiler/merge-ranges [[10 12] [1 3] [4 5] [2 4] [8 8]]))))
  (testing "parse-ucd-sentence-break extracts requested properties as sorted coalesced ranges"
    (let [sample (str "# Comment line\n\n"
                      "002E          ; ATerm # Po FULL STOP\n"
                      "0021          ; STerm # Po EXCLAMATION MARK\n"
                      "003F          ; STerm # Po QUESTION MARK\n"
                      "0028..0029    ; Close # Ps..Pe PARENS\n"
                      "002C          ; SContinue # Po COMMA\n"
                      "0041..005A    ; Upper # L& LATIN CAPITAL\n"
                      "0061..007A    ; Lower # L& LATIN SMALL\n"
                      "000A          ; LF # Cc ignored property\n")
          parsed (compiler/parse-ucd-sentence-break sample)]
      (is (= {:aterm [[0x002E 0x002E]]
              :close [[0x0028 0x0029]]
              :lower [[0x0061 0x007A]]
              :scontinue [[0x002C 0x002C]]
              :sterm [[0x0021 0x0021] [0x003F 0x003F]]
              :upper [[0x0041 0x005A]]}
             parsed))))
  (testing "parse-cldr-suppressions extracts standard SentenceBreak suppressions deterministically"
    (let [sample (str "<?xml version='1.0' encoding='UTF-8'?>\n"
                      "<!DOCTYPE ldml SYSTEM \"../../common/dtd/ldml.dtd\">\n"
                      "<ldml><segmentations><segmentation type=\"SentenceBreak\">"
                      "<suppressions type=\"standard\">"
                      "<suppression>vs.</suppression>"
                      "<suppression>Mr.</suppression>"
                      "<suppression>Mr.</suppression>"
                      "<suppression>Approx.</suppression>"
                      "</suppressions>"
                      "</segmentation></segmentations></ldml>")
          suppressions (compiler/parse-cldr-suppressions sample)]
      (is (= #{"Approx." "Mr." "vs."} suppressions))
      (is (= ["Approx." "Mr." "vs."] (vec suppressions)))))
  (testing "compiled runtime data contains expected CLDR and UCD entries"
    (let [data (spl/load-sentence-break-data)]
      (is (every? #(contains? (:suppressions data) %)
                  ["Mr." "Mrs." "Ms." "Prof." "vs." "Etc." "E.g." "I.e." "Approx." "Dept."]))
      (is (spl/in-ranges? (:sterm data) (int \!)))
      (is (spl/in-ranges? (:sterm data) (int \。)))
      (is (spl/in-ranges? (:aterm data) (int \.)))
      (is (spl/in-ranges? (:aterm data) (int \．)))
      (is (spl/in-ranges? (:close data) (int \”)))
      (is (spl/in-ranges? (:close data) (int \’)))
      (is (spl/in-ranges? (:close data) (int \»)))
      (is (spl/in-ranges? (:close data) (int \))))
      (is (spl/in-ranges? (:close data) (int \])))
      (is (spl/in-ranges? (:scontinue data) (int \,)))
      (is (spl/in-ranges? (:upper data) (int \A)))
      (is (spl/in-ranges? (:lower data) (int \a))))))

(deftest blank-front-matter
  (testing "a leading front matter block is emptied, keeping its lines"
    (is (= "\n\n\nText." (spl/blank-front-matter "---\nname: x\n---\nText."))))
  (testing "text without front matter is unchanged"
    (is (= "Text.\n\n---\n" (spl/blank-front-matter "Text.\n\n---\n")))))

(deftest report-lines
  (is (= ["a.md:3: ends mid-sentence; break lines only between sentences"]
         (spl/report-lines "a.md" [3]))))

;; Prose

(deftest one-sentence-per-line-passes
  (is (= [] (flagged "First sentence.\nSecond one!\nThird?\nFourth…\n"))))

(deftest hard-wrapped-paragraph-flags-each-line-ending-mid-sentence
  (is (= [1 2] (flagged "A sentence wrapped\nat a column, then. Another\nthat ends here.\n"))))

(deftest last-line-of-a-paragraph-is-never-flagged
  (is (= [] (flagged "No period here\n\nNor here\n"))))

(deftest closing-marks-after-the-punctuation-are-skipped
  (is (= [] (flagged "See (this one.)\n**Bold.**\n_Em._\n\"Quoted.\"\n`code.`\nEnd.\n"))))

(deftest line-ending-in-emphasis-or-a-link-without-punctuation-is-flagged
  (is (= [1 2] (flagged "Some **bold**\ntext and a [link](https://example.com)\nend.\n"))))

(deftest colon-and-semicolon-do-not-end-a-sentence
  (is (= [1 2] (flagged "The fix:\nrestart it; then\ncheck.\n"))))

(deftest line-ending-inside-a-code-span-is-flagged
  (is (= [1] (flagged "Run `nix\nfmt` first.\n"))))

;; Hard breaks

(deftest two-trailing-spaces-are-a-hard-break
  (is (= [] (flagged "**Label**  \nvalue\n"))))

(deftest trailing-backslash-is-a-hard-break
  (is (= [] (flagged "**Label**\\\nvalue\n"))))

(deftest lines-after-a-hard-break-are-still-checked
  (is (= [2] (flagged "Label\\\nvalue that\nwraps.\n"))))

;; Blocks

(deftest fenced-code-block-is-ignored
  (is (= [] (flagged (str "Intro.\n\n" fence "\ncode that\nwraps\n" fence "\n")))))

(deftest tilde-fence-inside-a-list-item-is-ignored
  (is (= [] (flagged "- Item.\n\n  ~~~\n  code that\n  wraps\n  ~~~\n"))))

(deftest indented-code-block-is-ignored
  (is (= [] (flagged "Intro.\n\n    code that\n    wraps\n"))))

(deftest table-is-ignored
  (is (= [] (flagged "| Name | Note |\n| ---- | ---- |\n| a    | no period |\n| b    | none |\n"))))

(deftest atx-and-setext-headings-are-ignored
  (is (= [] (flagged "# A heading\n\nA setext heading\nover two lines\n===\n"))))

(deftest html-block-is-ignored
  (is (= [] (flagged "<div>\nraw html that\nwraps\n</div>\n"))))

(deftest front-matter-is-ignored-and-line-numbers-still-match
  (is (= [8] (flagged "---\nname: x\ndescription: a value that\n\n  wraps\n---\n\nWrapped\nline.\n"))))

(deftest a-rule-that-is-not-front-matter-is-not-skipped
  (is (= [1] (flagged "Wrapped\nline.\n\n---\n"))))

;; Lists and block quotes

(deftest list-marker-lines-do-not-continue-the-paragraph-above
  (is (= [] (flagged "The lead-in\n- first item\n- second item\n"))))

(deftest tight-list-items-without-punctuation-pass
  (is (= [] (flagged "- one\n- two\n1. three\n2. four\n"))))

(deftest list-item-continuation-lines-are-checked
  (is (= [1] (flagged "- **Label.** A sentence that\n  wraps.\n  Next sentence.\n"))))

(deftest block-quote-lines-are-checked
  (is (= [1] (flagged "> A quote that\n> wraps.\n"))))

;; GitHub Flavored Markdown alerts

(deftest gfm-alert-lines-are-ignored
  (testing "all five GFM alert types pass with single- and multi-sentence bodies"
    (doseq [kind ["NOTE" "TIP" "IMPORTANT" "WARNING" "CAUTION"]]
      (is (= [] (flagged (str "> [!" kind "]\n> First sentence.\n> Second sentence.\n")))
          kind)
      (is (= [] (flagged (str "> [!" kind "]\n> Short note without period\n")))
          kind)))
  (testing "case-insensitive markers, tight prefixes, trailing spaces and list-indented alerts pass"
    (is (= [] (flagged "> [!note]\n> Lowercase alert.\n")))
    (is (= [] (flagged ">[!TIP]\n>No space after marker.\n")))
    (is (= [] (flagged ">   [!IMPORTANT] \n> Extra spacing.\n")))
    (is (= [] (flagged "- Intro.\n\n  > [!WARNING]\n  > Indented inside a list item.\n")))
    (is (= [] (flagged "- > [!CAUTION]\n  > Directly on a list item.\n")))
    (is (= [] (flagged "> > [!NOTE]\n> > Quoted alert.\n")))))

(deftest gfm-alert-body-wrapping-and-non-alert-markers-are-still-flagged
  (testing "wrapped body lines inside a GFM alert are still flagged while the marker line is not"
    (is (= [2] (flagged "> [!WARNING]\n> A sentence that\n> wraps.\n")))
    (is (= [2 3] (flagged "> [!IMPORTANT]\n> First sentence that\n> wraps. Second\n> sentence.\n")))
    (is (= [4] (flagged "> [!NOTE]\n> First paragraph.\n>\n> Second paragraph that\n> wraps.\n"))))
  (testing "alert-like markers outside the opening line of a block quote are still flagged"
    (is (= [1] (flagged "[!NOTE]\nNot in a block quote.\n")))
    (is (= [1] (flagged "> [!UNKNOWN]\n> Not a GFM alert type.\n")))
    (is (= [1] (flagged "> [!NOTE] extra text\n> Trailing text disqualifies the marker.\n")))
    (is (= [1] (flagged "> `[!NOTE]`\n> Inline code is not an alert.\n")))
    (is (= [1] (flagged "> \\[!NOTE\\]\n> Escaped brackets are not an alert.\n")))
    (is (= [1 2] (flagged "> First line\n> [!NOTE]\n> Third line.\n")))
    (is (= [3] (flagged "> First paragraph.\n>\n> [!NOTE]\n> Second paragraph.\n")))
    (is (= [2] (flagged ">\n> [!NOTE]\n> Preceded by a blank quote line.\n")))))

;; The command

(deftest a-clean-file-exits-0-and-prints-nothing
  (let [result (run (write "First sentence.\nSecond one.\n"))]
    (is (= [0 ""] [(:exit result) (:out result)]) (:err result))))

(deftest message-names-the-file-and-line
  (let [path (write "Wrapped\nline.\n")
        result (run path)]
    (is (= 1 (:exit result)) (:err result))
    (is (= (str path ":1: ends mid-sentence; break lines only between sentences\n") (:out result)))))

(deftest no-argument-is-a-usage-error
  (let [result (run)]
    (is (= 2 (:exit result)))
    (is (str/includes? (:err result) "Usage:"))))

(deftest help-prints-usage
  (let [result (run "--help")]
    (is (= 0 (:exit result)))
    (is (str/includes? (:out result) "Usage:"))))

(deftest missing-file-exits-2
  (let [result (run (str (fs/path *directory* "absent.md")))]
    (is (= 2 (:exit result)))
    (is (str/includes? (:err result) "absent.md"))))

(deftest reports-every-file
  (let [clean (write "Fine.\n" "clean.md")
        dirty (write "Not\nfine.\n" "dirty.md")
        result (run clean dirty)]
    (is (= 1 (:exit result)))
    (is (= [dirty] (map #(first (str/split % #":")) (str/split-lines (:out result)))))))

;; Argument parsing and uncertain-break reporting

(deftest parse-args
  (is (= {:mode :help} (spl/parse-args ["--help"])))
  (is (= {:mode :help} (spl/parse-args ["-h"])))
  (is (= {:mode :check :files ["a.md" "b.md"]} (spl/parse-args ["a.md" "b.md"])))
  (is (= {:mode :fix :files ["a.md"]} (spl/parse-args ["--fix" "a.md"])))
  (is (= {:mode :fix :files ["-weird.md"]} (spl/parse-args ["--fix" "--" "-weird.md"])))
  (is (contains? (spl/parse-args []) :error))
  (is (contains? (spl/parse-args ["--fix"]) :error))
  (is (contains? (spl/parse-args ["--unknown" "a.md"]) :error)))

(deftest report-uncertain
  (is (= ["a.md:2: uncertain break after \"e.g.\" — left unsplit"]
         (spl/report-uncertain "a.md" [{:line 2 :token "e.g."}]))))

;; Sentence splitting

(deftest split-sentences-basic
  (is (= {:lines ["First sentence." "Second one!" "Third?" "Fourth…"]
          :uncertains []}
         (spl/split-sentences "First sentence. Second one! Third? Fourth…")))
  (is (= {:lines ["See (this one.)" "**Bold.**" "_Em._" "\"Quoted.\"" "End."]
          :uncertains []}
         (spl/split-sentences "See (this one.) **Bold.** _Em._ \"Quoted.\" End."))))

(deftest split-sentences-inline-code-and-links
  (testing "punctuation inside inline code spans is never split"
    (is (= {:lines ["Run `git add .` before committing." "Then push."]
            :uncertains []}
           (spl/split-sentences "Run `git add .` before committing. Then push.")))
    (is (= {:lines ["Run `foo. Bar` now."]
            :uncertains []}
           (spl/split-sentences "Run `foo. Bar` now."))))
  (testing "sentences starting with inline code are split"
    (is (= {:lines ["Use `scripts/`." "`pytest.ini` holds options."]
            :uncertains []}
           (spl/split-sentences "Use `scripts/`. `pytest.ini` holds options."))))
  (testing "links with versioned URLs or punctuated text stay intact"
    (is (= {:lines ["See [Dr. Smith](https://example.com/v1.2)." "Next sentence."]
            :uncertains []}
           (spl/split-sentences "See [Dr. Smith](https://example.com/v1.2). Next sentence.")))))

(deftest split-sentences-unicode-close-and-terms
  (testing "Unicode Close marks (curly quotes, guillemets, parens, CJK brackets) stay attached to sentences"
    (is (= {:lines ["She said “Done.”" "He replied ‘Great!’" "They cheered «Oui.»" "(Note.)" "「完。」" "End."]
            :uncertains []}
           (spl/split-sentences "She said “Done.” He replied ‘Great!’ They cheered «Oui.» (Note.) 「完。」 End."))))
  (testing "Unicode STerm and ATerm characters split sentences when followed by whitespace"
    (is (= {:lines ["First！" "Second？" "Third。" "Fourth．" "Fifth."]
            :uncertains []}
           (spl/split-sentences "First！ Second？ Third。 Fourth． Fifth."))))
  (testing "SContinue after terminal punctuation is left unsplit as uncertain"
    (is (= {:lines ["Wait! — Really?"]
            :uncertains [{:line-offset 0 :token "!"}]}
           (spl/split-sentences "Wait! — Really?")))))

(deftest split-sentences-uncertain-breaks
  (testing "CLDR-sourced abbreviations and multi-dot abbreviations are left unsplit and reported"
    (is (= {:lines ["Use e.g. foo and i.e. bar."]
            :uncertains [{:line-offset 0 :token "e.g."}
                         {:line-offset 0 :token "i.e."}]}
           (spl/split-sentences "Use e.g. foo and i.e. bar.")))
    (is (= {:lines ["Ask Mr. Smith and Prof. Jones vs. Dept. leads."]
            :uncertains [{:line-offset 0 :token "Mr."}
                         {:line-offset 0 :token "Prof."}
                         {:line-offset 0 :token "vs."}
                         {:line-offset 0 :token "Dept."}]}
           (spl/split-sentences "Ask Mr. Smith and Prof. Jones vs. Dept. leads."))))
  (testing "CLDR suppressions are case-sensitive so common lowercase words still split"
    (is (= {:lines ["Follow the link." "It is on." "Next sentence."]
            :uncertains []}
           (spl/split-sentences "Follow the link. It is on. Next sentence."))))
  (testing "single-letter initials are left unsplit and reported"
    (is (= {:lines ["Written by J. R. Tolkien."]
            :uncertains [{:line-offset 0 :token "J."}
                         {:line-offset 0 :token "R."}]}
           (spl/split-sentences "Written by J. R. Tolkien."))))
  (testing "decimals and version numbers are left unsplit and reported"
    (is (= {:lines ["Pi is 3.14. Next sentence."]
            :uncertains [{:line-offset 0 :token "3.14."}]}
           (spl/split-sentences "Pi is 3.14. Next sentence.")))
    (is (= {:lines ["Upgrade to v1.2.0. Then restart."]
            :uncertains [{:line-offset 0 :token "v1.2.0."}]}
           (spl/split-sentences "Upgrade to v1.2.0. Then restart."))))
  (testing "lowercase continuation after terminal punctuation is left unsplit and reported"
    (is (= {:lines ["He asked \"why?\" and left."]
            :uncertains [{:line-offset 0 :token "?\""}]}
           (spl/split-sentences "He asked \"why?\" and left.")))))

;; Rewriting paragraphs with fix-text

(deftest fix-hard-wrapped-paragraph
  (let [input "A sentence wrapped\nat a column, then. Another\nthat ends here.\n"
        {:keys [text changed? uncertains]} (fixed input)]
    (is changed?)
    (is (= "A sentence wrapped at a column, then.\nAnother that ends here.\n" text))
    (is (= [] uncertains))
    (is (= [] (flagged text)))
    (is (not (:changed? (fixed text))))))

(deftest fix-preserves-clean-paragraphs-and-is-idempotent
  (let [input "First sentence.\nSecond one!\nThird?\nFourth…\n"
        {:keys [text changed? uncertains]} (fixed input)]
    (is (not changed?))
    (is (= input text))
    (is (= [] uncertains))))

(deftest fix-preserves-hard-breaks
  (testing "two trailing spaces are preserved"
    (let [input "**Label**  \nvalue\n"
          {:keys [text changed?]} (fixed input)]
      (is (not changed?))
      (is (= input text))))
  (testing "backslash hard break is preserved while wrapped lines after it are fixed"
    (let [input "Label\\\nvalue that\nwraps. Second\nsentence.\n"
          {:keys [text changed?]} (fixed input)]
      (is changed?)
      (is (= "Label\\\nvalue that wraps.\nSecond sentence.\n" text))
      (is (= [] (flagged text))))))

(deftest fix-leaves-ignored-blocks-untouched
  (let [input (str "---\nname: x\ndescription: a value that\n\n  wraps\n---\n\n"
                   "# Heading\n\n"
                   "A setext heading\nover two lines\n===\n\n"
                   "Wrapped\nparagraph.\n\n"
                   fence "\ncode that\nwraps\n" fence "\n\n"
                   "    indented code\n    that wraps\n\n"
                   "| Name | Note |\n| ---- | ---- |\n| a    | no period |\n\n"
                   "<div>\nraw html that\nwraps\n</div>\n")
        expected (str "---\nname: x\ndescription: a value that\n\n  wraps\n---\n\n"
                      "# Heading\n\n"
                      "A setext heading\nover two lines\n===\n\n"
                      "Wrapped paragraph.\n\n"
                      fence "\ncode that\nwraps\n" fence "\n\n"
                      "    indented code\n    that wraps\n\n"
                      "| Name | Note |\n| ---- | ---- |\n| a    | no period |\n\n"
                      "<div>\nraw html that\nwraps\n</div>\n")
        {:keys [text changed?]} (fixed input)]
    (is changed?)
    (is (= expected text))
    (is (= [] (flagged text)))))

(deftest fix-preserves-list-indentation
  (testing "unordered list item"
    (let [input "- **Label.** A sentence that\n  wraps.\n  Next sentence.\n"
          {:keys [text changed?]} (fixed input)]
      (is changed?)
      (is (= "- **Label.**\n  A sentence that wraps.\n  Next sentence.\n" text))
      (is (= [] (flagged text)))))
  (testing "ordered and nested list items"
    (let [input "1. First item that\n   wraps across lines. Second\n   sentence.\n   - Nested item that\n     also wraps.\n"
          {:keys [text changed?]} (fixed input)]
      (is changed?)
      (is (= "1. First item that wraps across lines.\n   Second sentence.\n   - Nested item that also wraps.\n" text))
      (is (= [] (flagged text)))))
  (testing "tight list items without punctuation are unchanged"
    (let [input "- one\n- two\n1. three\n2. four\n"
          {:keys [text changed?]} (fixed input)]
      (is (not changed?))
      (is (= input text)))))

(deftest fix-preserves-block-quotes
  (testing "single-level block quote"
    (let [input "> A quote that\n> wraps. Second\n> sentence.\n"
          {:keys [text changed?]} (fixed input)]
      (is changed?)
      (is (= "> A quote that wraps.\n> Second sentence.\n" text))
      (is (= [] (flagged text)))))
  (testing "nested block quote and quoted list"
    (let [input "> > Nested quote\n> > that wraps.\n\n> - Quoted list\n>   item that wraps. Next\n>   sentence.\n"
          {:keys [text changed?]} (fixed input)]
      (is changed?)
      (is (= "> > Nested quote that wraps.\n\n> - Quoted list item that wraps.\n>   Next sentence.\n" text))
      (is (= [] (flagged text))))))

(deftest fix-preserves-gfm-alerts
  (testing "clean GFM alerts are untouched"
    (let [input "> [!NOTE]\n> Useful information.\n> Second sentence.\n"
          {:keys [text changed? uncertains]} (fixed input)]
      (is (not changed?))
      (is (= input text))
      (is (= [] uncertains))))
  (testing "wrapped alert body is rewritten while keeping the alert marker on its own line"
    (let [input "> [!WARNING]\n> First sentence that\n> wraps. Second\n> sentence.\n"
          {:keys [text changed? uncertains]} (fixed input)]
      (is changed?)
      (is (= "> [!WARNING]\n> First sentence that wraps.\n> Second sentence.\n" text))
      (is (= [] uncertains))
      (is (= [] (flagged text)))
      (is (not (:changed? (fixed text))))))
  (testing "list-indented and list-prefixed alerts keep their indentation and marker intact"
    (let [input "- > [!CAUTION]\n  > First sentence that\n  > wraps. Second\n  > sentence.\n"
          {:keys [text changed?]} (fixed input)]
      (is changed?)
      (is (= "- > [!CAUTION]\n  > First sentence that wraps.\n  > Second sentence.\n" text))
      (is (= [] (flagged text)))))
  (testing "uncertain breaks inside a rewritten alert report post-fix line numbers below the marker"
    (let [input "> [!TIP]\n> Uses e.g. foo\n> and wraps.\n"
          {:keys [text changed? uncertains]} (fixed input)]
      (is changed?)
      (is (= "> [!TIP]\n> Uses e.g. foo and wraps.\n" text))
      (is (= [{:line 2 :token "e.g."}] uncertains))
      (is (= [] (flagged text))))))

(deftest fix-joins-wrapped-inline-code-and-links
  (let [input "Run `nix\nfmt` first. See [the\ndocs](https://example.com) next.\n"
        {:keys [text changed?]} (fixed input)]
    (is changed?)
    (is (= "Run `nix fmt` first.\nSee [the docs](https://example.com) next.\n" text))
    (is (= [] (flagged text)))))

(deftest fix-reports-uncertain-breaks-with-post-fix-line-numbers
  (let [input "Wrapped\nparagraph.\n\nUses e.g. foo\nand v1.2. Next.\n"
        {:keys [text changed? uncertains]} (fixed input)]
    (is changed?)
    (is (= "Wrapped paragraph.\n\nUses e.g. foo and v1.2. Next.\n" text))
    (is (= [{:line 3 :token "e.g."}
            {:line 3 :token "v1.2."}]
           uncertains))
    (is (= [] (flagged text)))))

(deftest fix-preserves-words-without-loss-or-change
  (let [input (str "First paragraph wraps\nacross two lines. Second\nsentence follows.\n\n"
                   "- Bullet item that\n  wraps on a column. Another\n  sentence in the item.\n"
                   "  - Nested bullet\n    wraps too.\n\n"
                   "Run `nix\nfmt` before [checking\nCI](https://example.com).\n")
        {:keys [text]} (fixed input)
        words #(str/split (str/trim %) #"\s+")]
    (is (= (words input) (words text)))
    (is (= [] (flagged text)))))

;; End-to-end --fix CLI tests

(deftest fix-cli-rewrites-file-in-place-and-is-idempotent
  (let [path (write "Wrapped\nline. Second\nline.\n")
        first-run (run "--fix" path)
        after-first (slurp path)
        second-run (run "--fix" path)
        check-run (run path)]
    (is (= [0 "" ""] [(:exit first-run) (:out first-run) (:err first-run)]))
    (is (= "Wrapped line.\nSecond line.\n" after-first))
    (is (= [0 "" ""] [(:exit second-run) (:out second-run) (:err second-run)]))
    (is (= after-first (slurp path)))
    (is (= [0 ""] [(:exit check-run) (:out check-run)]))))

(deftest fix-cli-lists-uncertain-breaks-on-stderr
  (let [path (write "Uses e.g. foo\nand wraps.\n")
        result (run "--fix" path)]
    (is (= 0 (:exit result)))
    (is (= "" (:out result)))
    (is (= (str path ":1: uncertain break after \"e.g.\" — left unsplit\n") (:err result)))
    (is (= "Uses e.g. foo and wraps.\n" (slurp path)))))

(deftest fix-cli-usage-and-error-exit-codes
  (is (= 2 (:exit (run "--fix"))))
  (is (= 2 (:exit (run "--unknown" (write "Fine.\n")))))
  (is (= 2 (:exit (run "--fix" (str (fs/path *directory* "absent.md")))))))

(deftest cli-ignores-gfm-alerts-and-fixes-wrapped-alert-bodies
  (let [clean (write "> [!NOTE]\n> First sentence.\n> Second sentence.\n" "clean-alert.md")
        wrapped (write "> [!WARNING]\n> Wrapped\n> body. Second\n> sentence.\n" "wrapped-alert.md")
        clean-check (run clean)
        wrapped-check (run wrapped)
        wrapped-fix (run "--fix" wrapped)
        after-fix (run wrapped)]
    (is (= [0 ""] [(:exit clean-check) (:out clean-check)]) (:err clean-check))
    (is (= 1 (:exit wrapped-check)))
    (is (= (str wrapped ":2: ends mid-sentence; break lines only between sentences\n"
                wrapped ":3: ends mid-sentence; break lines only between sentences\n")
           (:out wrapped-check)))
    (is (= [0 "" ""] [(:exit wrapped-fix) (:out wrapped-fix) (:err wrapped-fix)]))
    (is (= "> [!WARNING]\n> Wrapped body.\n> Second sentence.\n" (slurp wrapped)))
    (is (= [0 ""] [(:exit after-fix) (:out after-fix)]))))
