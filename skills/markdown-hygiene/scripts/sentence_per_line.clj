#!/usr/bin/env bb
;; Flag Markdown paragraph lines that end mid-sentence, or convert hard-wrapped paragraphs in place.
;;
;; Why it exists: a Markdown file keeps one sentence per line, so a diff, a blame or a review
;; comment lands on one sentence, and no formatter splits sentences. This finds the lines that
;; break a sentence in two, and with `--fix` rewrites each flagged paragraph in place.
;;
;; Takes: Markdown files as arguments, optionally preceded by `--fix`. A line is flagged when it
;; sits inside a paragraph (in a list item or a block quote too), another line of the same
;; paragraph follows it, and it ends without terminal punctuation (UAX #29 STerm/ATerm or …,
;; before any closing emphasis, code, bracket or quote marks). Code blocks, tables, headings, HTML
;; blocks, YAML front matter, GitHub Flavored Markdown alert lines (`> [!NOTE]`, `> [!TIP]`,
;; `> [!IMPORTANT]`, `> [!WARNING]`, `> [!CAUTION]`) opening a block quote, the last line of each
;; paragraph, a line followed by a list item, and a line ending in a hard break (2 trailing spaces
;; or a backslash) are never flagged.
;;
;; With `--fix`, each flagged paragraph is joined across soft breaks and split after each
;; confident sentence break, preserving list indentation, block-quote `>` prefixes, opening GitHub
;; alert markers and hard line breaks. Uncertain breaks (such as CLDR sentence-break suppressions,
;; decimals, version numbers or lowercase continuations) are left unsplit and listed on stderr.
;;
;; The parser decides which lines are paragraph lines; each one's own text decides how it ends,
;; since cmark-gfm's positions for inlines go wrong after a backslash hard break.
;;
;;     markdown-sentence-per-line README.md docs/*.md
;;     markdown-sentence-per-line --fix README.md docs/*.md
;;     bb scripts/sentence_per_line.clj README.md
;;
;; Prints `FILE:LINE: ...` for each flagged line. Exits 0 when nothing is flagged (or `--fix`
;; completes without errors), 1 when a line is flagged in check mode, and 2 on a usage error or a
;; file it can't read, write or parse.
;;
;; Parses with `cmark-gfm --sourcepos --to xml`, which must be on PATH, read through
;; clojure.data.xml. Sentence-break properties and abbreviation suppressions are read from the
;; compiled UCD + CLDR EDN file named by `SENTENCE_BREAK_DATA`.

(ns sentence-per-line
  (:require [babashka.cli :as cli]
            [babashka.process :as process]
            [clojure.data.xml :as xml]
            [clojure.edn :as edn]
            [clojure.string :as str]))

(def usage
  "Usage: markdown-sentence-per-line [--fix] FILE...

Flag each Markdown paragraph line that ends mid-sentence, so every sentence sits on a line of
its own. Prints FILE:LINE for each one; exits 0 when none is found, 1 when one is, 2 on an
error.

With --fix, rewrite each flagged paragraph in place: join its lines and break after each
confident sentence break, keeping list indentation, block-quote prefixes and hard line breaks.
Uncertain breaks (abbreviations, decimals, version numbers) are left unsplit and listed on
stderr.")

(def ^:private front-matter-fences #{"---" "..."})

(def ^:private gfm-alert-types
  #{"NOTE" "TIP" "IMPORTANT" "WARNING" "CAUTION"})

(def ^:private markdown-closing-marks #{\* \_ \` \~})

(def ^:private markdown-opening-marks #{\* \_ \~})

;; Data loading (shell boundary, lazily cached for convenience arities)

(defn load-sentence-break-data
  "Load the compiled UCD + CLDR EDN data file from `path` (or `$SENTENCE_BREAK_DATA`)."
  ([] (load-sentence-break-data (System/getenv "SENTENCE_BREAK_DATA")))
  ([path]
   (when (str/blank? path)
     (throw (ex-info "SENTENCE_BREAK_DATA is not set; run inside `nix develop` or via `markdown-sentence-per-line`."
                     {:env "SENTENCE_BREAK_DATA"})))
   (edn/read-string (slurp path))))

(def ^:private default-data
  (delay (load-sentence-break-data)))

;; Pure core: Unicode codepoint range lookups

(defn in-ranges?
  "Whether integer codepoint `cp` falls within any `[lo hi]` pair in sorted vector `ranges`."
  [ranges cp]
  (loop [low 0
         high (dec (count ranges))]
    (if (> low high)
      false
      (let [mid (quot (+ low high) 2)
            [lo hi] (nth ranges mid)]
        (cond
          (< cp lo) (recur low (dec mid))
          (> cp hi) (recur (inc mid) high)
          :else true)))))

(defn- sterm? [data ch]
  (and ch (in-ranges? (:sterm data) (int ch))))

(defn- aterm? [data ch]
  (and ch (in-ranges? (:aterm data) (int ch))))

(defn- close-char? [data ch]
  (and ch (in-ranges? (:close data) (int ch))))

(defn- scontinue? [data ch]
  (and ch (in-ranges? (:scontinue data) (int ch))))

(defn- upper? [data ch]
  (and ch (in-ranges? (:upper data) (int ch))))

(defn- lower? [data ch]
  (and ch (in-ranges? (:lower data) (int ch))))

(defn- letter? [data ch]
  (or (upper? data ch) (lower? data ch)))

(defn- terminal-punct? [data ch]
  (and ch (or (sterm? data ch)
              (aterm? data ch)
              (= \… ch))))

(defn- closing-mark-no-space? [data ch]
  (and ch (or (close-char? data ch)
              (contains? markdown-closing-marks ch))))

(defn- closing-mark? [data ch]
  (and ch (or (closing-mark-no-space? data ch)
              (Character/isWhitespace ^char ch))))

(defn- opening-mark? [data ch]
  (and ch (or (close-char? data ch)
              (contains? markdown-opening-marks ch))))

;; Pure core: CLI argument parsing and check mode

(def ^:private cli-spec
  {:fix  {:coerce :boolean
          :desc "Rewrite flagged paragraphs in place"}
   :help {:alias :h
          :coerce :boolean
          :desc "Show usage help"}})

(defn parse-args
  "Parse CLI arguments into a mode map:
  {:mode :help}, {:mode :check :files [...]}, {:mode :fix :files [...]}, or {:error msg}."
  [args]
  (try
    (let [opts (cli/parse-opts args {:spec cli-spec
                                     :restrict true
                                     :no-keyword-opts true})
          files (vec (get-in (meta opts) [:org.babashka/cli :args]))]
      (cond
        (:help opts) {:mode :help}
        (empty? files) {:error usage}
        :else {:mode (if (:fix opts) :fix :check) :files files}))
    (catch clojure.lang.ExceptionInfo e
      (let [{:keys [type msg]} (ex-data e)]
        (if (= :org.babashka/cli type)
          {:error (str (or msg (ex-message e)) "\n\n" usage)}
          (throw e))))))

(defn blank-front-matter
  "The text with a leading YAML front matter block's lines emptied, so line numbers still match
  the file and the parser reads no paragraph from it."
  [text]
  (let [lines (str/split-lines text)
        fence? #(contains? front-matter-fences (str/trimr %))
        close (when (and (seq lines) (= "---" (str/trimr (first lines))))
                (some #(when (fence? (nth lines %)) %) (range 1 (count lines))))]
    (if close
      (str/join "\n" (concat (repeat (inc close) "") (drop (inc close) lines)))
      text)))

(defn- node-name [node]
  (when (xml/element? node) (name (:tag node))))

(defn- source-span
  "The start line, start column, and end line of a node's `sourcepos` attribute, \"L:C-L:C\"."
  [node]
  (when-let [sourcepos (get-in node [:attrs :sourcepos])]
    (let [[start end] (str/split sourcepos #"-")
          [start-line start-col] (str/split start #":")
          [end-line _] (str/split end #":")]
      {:start-line (parse-long start-line)
       :start-col (parse-long start-col)
       :end-line (parse-long end-line)})))

(defn hard-break?
  "Whether a source line ends in a hard line break: 2 or more spaces, or a backslash."
  [line]
  (or (str/ends-with? line "  ") (str/ends-with? line "\\")))

(defn gfm-alert-marker?
  "Whether paragraph text `s` is a GitHub Flavored Markdown alert marker
  (`[!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]`, or `[!CAUTION]`, case-insensitively)."
  [s]
  (let [trimmed (str/trim s)]
    (and (str/starts-with? trimmed "[!")
         (str/ends-with? trimmed "]")
         (contains? gfm-alert-types
                    (str/upper-case (subs trimmed 2 (dec (count trimmed))))))))

(defn ends-sentence?
  "Whether a source line's text ends with terminal punctuation, before any closing emphasis,
  code, bracket or quote marks."
  ([line] (ends-sentence? @default-data line))
  ([data line]
   (let [trailing (count (take-while #(closing-mark? data %) (reverse line)))
         candidate (last (drop-last trailing line))]
     (boolean (terminal-punct? data candidate)))))

(defn- paragraph-spans
  "Paragraph source spans in `document`, in document order, each annotated with
  `:block-quote-start?` when the paragraph opens a block quote on the quote's first line."
  [document]
  (let [walk (fn walk [node block-quote-start-line]
               (when (xml/element? node)
                 (case (node-name node)
                   "paragraph"
                   (when-let [span (source-span node)]
                     [(assoc span :block-quote-start? (= block-quote-start-line (:start-line span)))])

                   "block_quote"
                   (let [bq-start (:start-line (source-span node))
                         children (filter xml/element? (:content node))]
                     (mapcat (fn [idx child]
                               (walk child (when (zero? idx) bq-start)))
                             (range)
                             children))

                   (mapcat #(walk % nil) (filter xml/element? (:content node))))))]
    (walk document nil)))

(defn- paragraph-starts-with-alert?
  "Whether paragraph `span` opens a block quote with a GitHub Flavored Markdown alert marker."
  [lines {:keys [start-line start-col block-quote-start?]}]
  (boolean
   (and block-quote-start?
        (let [line (nth lines (dec start-line) "")
              prefix-len (min (dec start-col) (count line))]
          (gfm-alert-marker? (subs line prefix-len))))))

(defn- paragraph-check-lines
  "Line numbers within paragraph `span` to check for mid-sentence breaks: every line except the
  paragraph's last line and any opening GitHub alert marker line."
  [lines {:keys [start-line end-line] :as span}]
  (let [first-checked (if (paragraph-starts-with-alert? lines span)
                        (inc start-line)
                        start-line)]
    (range first-checked end-line)))

(defn- line-flagged? [data lines line-num]
  (let [line (nth lines (dec line-num) "")]
    (not (or (hard-break? line) (ends-sentence? data line)))))

(defn flagged-lines
  "The sorted numbers of the lines that end mid-sentence: every line of a paragraph in the parsed
  document but its last, unless it is an opening GitHub alert marker in a block quote, ends a
  sentence, or ends in a hard break. `lines` is the source the document was parsed from, split
  into lines."
  ([document lines] (flagged-lines @default-data document lines))
  ([data document lines]
   (->> (paragraph-spans document)
        (mapcat #(paragraph-check-lines lines %))
        (filter #(line-flagged? data lines %))
        distinct
        sort)))

(defn report-lines [path lines]
  (map #(str path ":" % ": ends mid-sentence; break lines only between sentences") lines))

(defn report-uncertain [path uncertains]
  (map (fn [{:keys [line token]}]
         (str path ":" line ": uncertain break after \"" token "\" — left unsplit"))
       uncertains))

;; Paragraph rewriting (pure core)

(defn- ascii-letter? [ch]
  (and ch (or (<= (int \a) (int ch) (int \z))
              (<= (int \A) (int ch) (int \Z)))))

(defn- html-tag-start? [s i]
  (and (= \< (nth s i))
       (< (inc i) (count s))
       (let [next-ch (nth s (inc i))]
         (or (ascii-letter? next-ch) (#{\/ \! \?} next-ch)))
       (some? (str/index-of s ">" (inc i)))))

(defn- count-run [s i ch]
  (let [len (count s)]
    (loop [j i]
      (if (and (< j len) (= ch (nth s j)))
        (recur (inc j))
        (- j i)))))

(defn- has-matching-backticks? [s start-idx n]
  (let [len (count s)]
    (loop [j start-idx]
      (cond
        (>= j len) false
        (= \` (nth s j))
        (let [k (count-run s j \`)]
          (if (= k n)
            true
            (recur (+ j k))))
        :else (recur (inc j))))))

(defn- has-matching-paren? [s start-idx]
  (let [len (count s)]
    (loop [j start-idx
           depth 1]
      (cond
        (zero? depth) true
        (>= j len) false
        (= \\ (nth s j)) (recur (+ j 2) depth)
        (= \( (nth s j)) (recur (inc j) (inc depth))
        (= \) (nth s j)) (recur (inc j) (dec depth))
        :else (recur (inc j) depth)))))

(defn- extract-word-before-dot
  "Extract the token ending at `punct-idx` (inclusive), stripping leading opening marks."
  [data s punct-idx]
  (let [start (loop [j (dec punct-idx)]
                (if (and (>= j 0) (not (Character/isWhitespace ^char (nth s j))))
                  (recur (dec j))
                  (inc j)))
        raw (subs s start (inc punct-idx))]
    (str/join (drop-while #(opening-mark? data %) raw))))

(defn- lowercase-continuation?
  "Whether the text starting at `next-start` begins with a lowercase prose word (not inline code)."
  [data s next-start]
  (let [first-ch (nth s next-start)]
    (if (= \` first-ch)
      false
      (let [len (count s)
            letter-idx (loop [j next-start]
                         (if (and (< j len) (opening-mark? data (nth s j)))
                           (recur (inc j))
                           j))]
        (and (< letter-idx len)
             (lower? data (nth s letter-idx)))))))

(defn- classify-break
  "Classify a candidate sentence break at `punct-idx` followed by next non-whitespace token at
  `next-start`. Returns :split or :uncertain."
  [data s punct-idx next-start]
  (let [ch (nth s punct-idx)
        next-ch (nth s next-start)]
    (cond
      ;; UAX #29 SB8a: do not split before SContinue, STerm, or ATerm
      (or (scontinue? data next-ch)
          (sterm? data next-ch)
          (aterm? data next-ch))
      :uncertain

      (not (aterm? data ch))
      (if (lowercase-continuation? data s next-start) :uncertain :split)

      :else
      (let [prev-ch (when (pos? punct-idx) (nth s (dec punct-idx)))
            after-link-or-code? (contains? #{\) \`} prev-ch)]
        (if after-link-or-code?
          (if (lowercase-continuation? data s next-start) :uncertain :split)
          (let [token (extract-word-before-dot data s punct-idx)
                word (subs token 0 (dec (count token)))]
            (cond
              ;; Ellipsis "..."
              (str/ends-with? word "..")
              (if (lowercase-continuation? data s next-start) :uncertain :split)

              ;; CLDR sentence-break suppression (exact case, with trailing period)
              (contains? (:suppressions data) token)
              :uncertain

              ;; Multi-dot abbreviation such as e.g., i.e., a.m., U.S., Ph.D.
              (re-matches #"(?:\p{L}{1,2}\.)+\p{L}" word)
              :uncertain

              ;; Single-letter initial such as J. R. R. Tolkien
              (and (= 1 (count word)) (letter? data (first word)))
              :uncertain

              ;; Decimal or version number such as 3.14., v1.2., 1.0.0., or "3. 14"
              (or (re-find #"\d\.\d" word)
                  (and (re-matches #"\d+" word) (Character/isDigit ^char next-ch)))
              :uncertain

              ;; Lowercase continuation after a period
              (lowercase-continuation? data s next-start)
              :uncertain

              :else :split)))))))

(defn split-sentences
  "Split a single joined soft-line segment into one sentence per line, returning
  {:lines [...] :uncertains [{:line-offset n :token \"...\"}]}.
  Does not split inside inline code spans, Markdown links or HTML tags."
  ([s] (split-sentences @default-data s))
  ([data s]
   (let [len (count s)]
     (loop [i 0
            in-code nil
            bracket-depth 0
            dest-depth 0
            in-html? false
            line-start 0
            lines []
            uncertains []]
       (if (>= i len)
         {:lines (conj lines (subs s line-start))
          :uncertains uncertains}
         (let [ch (nth s i)]
           (cond
             in-code
             (if (= \` ch)
               (let [k (count-run s i \`)]
                 (recur (+ i k) (when-not (= k in-code) in-code)
                        bracket-depth dest-depth in-html? line-start lines uncertains))
               (recur (inc i) in-code bracket-depth dest-depth in-html? line-start lines uncertains))

             in-html?
             (recur (inc i) nil bracket-depth dest-depth (not= \> ch) line-start lines uncertains)

             (pos? dest-depth)
             (cond
               (= \\ ch) (recur (min len (+ i 2)) nil bracket-depth dest-depth false line-start lines uncertains)
               (= \( ch) (recur (inc i) nil bracket-depth (inc dest-depth) false line-start lines uncertains)
               (= \) ch) (recur (inc i) nil bracket-depth (dec dest-depth) false line-start lines uncertains)
               :else (recur (inc i) nil bracket-depth dest-depth false line-start lines uncertains))

             (= \\ ch)
             (recur (min len (+ i 2)) nil bracket-depth 0 false line-start lines uncertains)

             (= \` ch)
             (let [k (count-run s i \`)]
               (if (has-matching-backticks? s (+ i k) k)
                 (recur (+ i k) k bracket-depth 0 false line-start lines uncertains)
                 (recur (+ i k) nil bracket-depth 0 false line-start lines uncertains)))

             (html-tag-start? s i)
             (recur (inc i) nil bracket-depth 0 true line-start lines uncertains)

             (= \[ ch)
             (recur (inc i) nil (inc bracket-depth) 0 false line-start lines uncertains)

             (and (= \] ch) (pos? bracket-depth))
             (let [new-depth (dec bracket-depth)]
               (if (and (zero? new-depth)
                        (< (inc i) len)
                        (= \( (nth s (inc i)))
                        (has-matching-paren? s (+ i 2)))
                 (recur (+ i 2) nil 0 1 false line-start lines uncertains)
                 (recur (inc i) nil new-depth 0 false line-start lines uncertains)))

             (and (zero? bracket-depth) (terminal-punct? data ch))
             (let [after-close (loop [j (inc i)]
                                 (if (and (< j len) (closing-mark-no-space? data (nth s j)))
                                   (recur (inc j))
                                   j))
                   after-space (loop [j after-close]
                                 (if (and (< j len) (Character/isWhitespace ^char (nth s j)))
                                   (recur (inc j))
                                   j))]
               (if (and (> after-space after-close) (< after-space len))
                 (case (classify-break data s i after-space)
                   :split
                   (recur after-space nil 0 0 false after-space
                          (conj lines (subs s line-start after-close))
                          uncertains)
                   :uncertain
                   (let [token (if (aterm? data ch)
                                 (extract-word-before-dot data s i)
                                 (subs s i after-close))]
                     (recur after-space nil 0 0 false line-start lines
                            (conj uncertains {:line-offset (count lines) :token token}))))
                 (recur (inc i) nil 0 0 false line-start lines uncertains)))

             :else
             (recur (inc i) nil bracket-depth 0 false line-start lines uncertains))))))))

(defn- continuation-prefix
  "Turn a paragraph's first-line prefix (such as \"- \", \"1. \", \"> - \") into the prefix for
  its continuation lines: keep block-quote `>` markers and whitespace, replace list-marker
  characters with spaces of the same width."
  [first-prefix]
  (apply str (map #(if (#{\> \space \tab} %) % \space) first-prefix)))

(defn- strip-continuation-prefix
  "Strip up to `quote-depth` leading `>` block-quote markers (with surrounding spaces) and
  leading indentation from a paragraph continuation line."
  [line quote-depth]
  (let [after-quotes
        (loop [s line
               remaining quote-depth]
          (if (zero? remaining)
            s
            (let [trimmed (str/triml s)]
              (if (str/starts-with? trimmed ">")
                (recur (subs trimmed 1) (dec remaining))
                s))))]
    (str/triml after-quotes)))

(defn- split-hard-break-segments
  "Group paragraph content lines into segments separated by hard line breaks, so lines are never
  joined across a hard break."
  [content-lines]
  (let [[completed current]
        (reduce (fn [[done cur] line]
                  (let [next-cur (conj cur line)]
                    (if (hard-break? line)
                      [(conj done next-cur) []]
                      [done next-cur])))
                [[] []]
                content-lines)]
    (if (seq current) (conj completed current) completed)))

(defn- join-segment [segment]
  (let [last-line (peek segment)
        leading (pop segment)]
    (str/join " " (conj (mapv str/trimr leading) last-line))))

(defn rewrite-paragraph
  "Rewrite a paragraph's source lines into one sentence per line, keeping its list indentation,
  block-quote prefixes, opening GitHub alert marker and hard line breaks. Returns
  {:lines [...] :uncertains [...]}."
  ([para-lines start-col] (rewrite-paragraph @default-data para-lines start-col false))
  ([data para-lines start-col] (rewrite-paragraph data para-lines start-col false))
  ([data para-lines start-col alert?]
   (let [first-line (first para-lines)
         prefix-len (min (dec start-col) (count first-line))
         first-prefix (subs first-line 0 prefix-len)
         cont-prefix (continuation-prefix first-prefix)
         quote-depth (count (filter #(= \> %) first-prefix))
         first-content (subs first-line prefix-len)
         rest-content (map #(strip-continuation-prefix % quote-depth) (rest para-lines))
         [initial-lines body-content] (if alert?
                                        [[first-content] rest-content]
                                        [[] (cons first-content rest-content)])
         segments (split-hard-break-segments body-content)
         {:keys [lines uncertains]}
         (reduce (fn [{:keys [lines uncertains]} segment]
                   (let [joined (join-segment segment)
                         res (split-sentences data joined)
                         base (count lines)
                         shifted (mapv #(update % :line-offset + base) (:uncertains res))]
                     {:lines (into lines (:lines res))
                      :uncertains (into uncertains shifted)}))
                 {:lines initial-lines :uncertains []}
                 segments)
         prefixed (into [(str first-prefix (first lines))]
                        (map #(str cont-prefix %) (rest lines)))]
     {:lines prefixed :uncertains uncertains})))

(defn- paragraph-flagged? [data lines span]
  (boolean (some #(line-flagged? data lines %) (paragraph-check-lines lines span))))

(defn fix-text
  "Rewrite each flagged paragraph in `text` (parsed into `document`) in place.
  Returns {:text string :changed? bool :uncertains [{:line n :token \"...\"}]}."
  ([document text] (fix-text @default-data document text))
  ([data document text]
   (let [orig-lines (str/split text #"\r?\n" -1)
         flagged-paras (->> (paragraph-spans document)
                            (filter #(paragraph-flagged? data orig-lines %)))
         {:keys [cursor out-lines uncertains]}
         (reduce (fn [{:keys [cursor out-lines uncertains]}
                      {:keys [start-line start-col end-line] :as span}]
                   (let [before (subvec orig-lines (dec cursor) (dec start-line))
                         out-before (into out-lines before)
                         base-line (inc (count out-before))
                         para-lines (subvec orig-lines (dec start-line) end-line)
                         alert? (paragraph-starts-with-alert? orig-lines span)
                         rewritten (rewrite-paragraph data para-lines start-col alert?)
                         shifted (mapv (fn [{:keys [line-offset token]}]
                                         {:line (+ base-line line-offset) :token token})
                                       (:uncertains rewritten))]
                     {:cursor (inc end-line)
                      :out-lines (into out-before (:lines rewritten))
                      :uncertains (into uncertains shifted)}))
                 {:cursor 1 :out-lines [] :uncertains []}
                 flagged-paras)
         final-lines (into out-lines (subvec orig-lines (dec cursor)))
         new-text (str/join "\n" final-lines)]
     {:text new-text
      :changed? (not= new-text text)
      :uncertains uncertains})))

;; Effectful shell

;; Compromise: plan node write-babashka-markdown-library
(defn parse-markdown
  "The document tree of Markdown text, from cmark-gfm's XML with source positions."
  [text]
  (-> (process/shell {:in text :out :string}
                     "cmark-gfm" "--sourcepos" "--to" "xml"
                     "--extension" "table" "--extension" "strikethrough"
                     "--extension" "autolink" "--extension" "tasklist")
      :out
      (xml/parse-str :support-dtd false)))

(defn check-file [data path]
  (try
    (let [text (blank-front-matter (slurp path))]
      {:path path
       :lines (flagged-lines data (parse-markdown text) (str/split-lines text))})
    (catch Exception error
      {:path path :error (ex-message error)})))

(defn fix-file! [data path]
  (try
    (let [original (slurp path)
          document (parse-markdown (blank-front-matter original))
          {:keys [text changed? uncertains]} (fix-text data document original)]
      (when changed?
        (spit path text))
      {:path path :changed? changed? :uncertains uncertains})
    (catch Exception error
      {:path path :error (ex-message error)})))

(defn -main [& args]
  (let [{:keys [mode files error]} (parse-args args)]
    (cond
      error (do (binding [*out* *err*] (println error)) 2)
      (= :help mode) (do (println usage) 0)
      :else
      (let [data (try
                   (load-sentence-break-data)
                   (catch Exception e
                     (binding [*out* *err*] (println (ex-message e)))
                     nil))]
        (if (nil? data)
          2
          (if (= :fix mode)
            (let [results (mapv #(fix-file! data %) files)]
              (doseq [{:keys [path uncertains error]} results]
                (binding [*out* *err*]
                  (if error
                    (println (str path ": " error))
                    (run! println (report-uncertain path uncertains)))))
              (if (some :error results) 2 0))
            (let [results (mapv #(check-file data %) files)]
              (doseq [{:keys [path lines error]} results]
                (if error
                  (binding [*out* *err*] (println (str path ": " error)))
                  (run! println (report-lines path lines))))
              (cond
                (some :error results) 2
                (some (comp seq :lines) results) 1
                :else 0))))))))

(when (= *file* (System/getProperty "babashka.file"))
  (System/exit (apply -main *command-line-args*)))
