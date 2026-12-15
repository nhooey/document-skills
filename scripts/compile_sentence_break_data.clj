#!/usr/bin/env bb
;; Compile Unicode UCD SentenceBreakProperty.txt and CLDR common/segments/en.xml into a
;; deterministic EDN data file for sentence-per-line.
;;
;; Usage:
;;   bb scripts/compile_sentence_break_data.clj <SentenceBreakProperty.txt> <en.xml> <out.edn>

(ns compile-sentence-break-data
  (:require [clojure.data.xml :as xml]
            [clojure.string :as str]))

(def ^:private ucd-properties
  {"ATerm" :aterm
   "Close" :close
   "Lower" :lower
   "SContinue" :scontinue
   "STerm" :sterm
   "Upper" :upper})

(defn- parse-hex [s]
  (Long/parseLong (str/trim s) 16))

(defn- parse-range [spec]
  (if-let [idx (str/index-of spec "..")]
    [(parse-hex (subs spec 0 idx))
     (parse-hex (subs spec (+ idx 2)))]
    (let [cp (parse-hex spec)]
      [cp cp])))

(defn merge-ranges
  "Sort and coalesce adjacent or overlapping `[lo hi]` codepoint ranges."
  [ranges]
  (reduce (fn [acc [lo hi]]
            (if (empty? acc)
              [[lo hi]]
              (let [[prev-lo prev-hi] (peek acc)]
                (if (<= lo (inc prev-hi))
                  (conj (pop acc) [prev-lo (max prev-hi hi)])
                  (conj acc [lo hi])))))
          []
          (sort ranges)))

(defn parse-ucd-sentence-break
  "Parse UCD SentenceBreakProperty.txt into a sorted map of property keywords
  (`:aterm`, `:close`, `:lower`, `:scontinue`, `:sterm`, `:upper`) to sorted,
  coalesced vectors of `[lo hi]` codepoint pairs."
  [text]
  (let [grouped
        (reduce (fn [acc line]
                  (let [stripped (str/trim (first (str/split line #"#" 2)))]
                    (if (str/blank? stripped)
                      acc
                      (let [[range-part prop-part] (str/split stripped #";" 2)
                            prop-key (get ucd-properties (some-> prop-part str/trim))]
                        (if prop-key
                          (update acc prop-key (fnil conj []) (parse-range (str/trim range-part)))
                          acc)))))
                {}
                (str/split-lines text))]
    (into (sorted-map)
          (map (fn [[_ k]] [k (merge-ranges (get grouped k []))])
               ucd-properties))))

(defn- element-text [node]
  (->> (:content node)
       (filter string?)
       (apply str)
       str/trim))

(defn- find-elements [node tag-name]
  (->> (tree-seq xml/element? :content node)
       (filter #(and (xml/element? %) (= tag-name (name (:tag %)))))))

(defn parse-cldr-suppressions
  "Parse CLDR common/segments/<lang>.xml `<suppressions type=\"standard\">`
  entries into a deterministic sorted set of suppression strings."
  [xml-text]
  (let [doc (xml/parse-str xml-text :support-dtd false)
        sentence-breaks (->> (find-elements doc "segmentation")
                             (filter #(= "SentenceBreak" (get-in % [:attrs :type]))))
        standard-groups (->> sentence-breaks
                             (mapcat #(find-elements % "suppressions"))
                             (filter #(= "standard" (get-in % [:attrs :type]))))]
    (->> standard-groups
         (mapcat #(find-elements % "suppression"))
         (map element-text)
         (remove str/blank?)
         (into (sorted-set)))))

(defn compile-data
  "Compile UCD SentenceBreakProperty.txt text and CLDR segments XML text into a
  deterministic map ready for EDN serialization."
  [ucd-text cldr-xml-text]
  (-> (parse-ucd-sentence-break ucd-text)
      (assoc :suppressions (parse-cldr-suppressions cldr-xml-text))))

(defn -main [& args]
  (if (not= 3 (count args))
    (do
      (binding [*out* *err*]
        (println "Usage: compile_sentence_break_data.clj <SentenceBreakProperty.txt> <en.xml> <out.edn>"))
      2)
    (let [[ucd-path cldr-path out-path] args
          data (compile-data (slurp ucd-path) (slurp cldr-path))]
      (spit out-path (str (pr-str data) "\n"))
      0)))

(when (= *file* (System/getProperty "babashka.file"))
  (System/exit (apply -main *command-line-args*)))
