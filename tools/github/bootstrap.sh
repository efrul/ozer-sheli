#!/usr/bin/env bash
# Creates or updates the repository's labels (docs/dev/github.md §3) and milestones v0.1 ... v1.0 (docs/roadmap.md).
#
#   tools/github/bootstrap.sh [OWNER/REPO] [--dry-run]
#
# The repository comes from the argument, else $GITHUB_REPOSITORY. Needs `gh` logged in with write access
# to the repository's issues. Idempotent: labels and milestones that exist are updated in place (color,
# description), missing ones are created, nothing is deleted. Only REST calls through `gh api`.
# --dry-run prints the plan without calling GitHub. $GH replaces the gh binary (used by the tests).
set -euo pipefail

GH="${GH:-gh}"

# name|color|description (GitHub allows 100 characters of description)
LABELS=(
  "type:feat|a2eeef|יכולת חדשה"
  "type:fix|d73a4a|תיקון באג"
  "type:docs|0075ca|תיעוד בלבד"
  "type:chore|ededed|תחזוקה, גרסאות ותלויות"
  "type:refactor|d4c5f9|שינוי מבנה בלי שינוי התנהגות"
  "type:test|bfd4f2|בדיקות בלבד"
  "area:nlu|c5def5|הבנת שפה: core/nlu, nlu-data ומבחן ההבנה"
  "area:skills|c5def5|חבילות כישורים, core/skills והכלי ozer"
  "area:engine|c5def5|Plan IR, PlanRunner ו-builtins"
  "area:app|c5def5|האפליקציה: מסכים, חלון העוזר, דיבור ונתונים"
  "area:ui|c5def5|ערכת העיצוב והרכיבים (android/designsystem)"
  "area:widgets|c5def5|ווידג'טים למסך הבית"
  "area:automation|c5def5|אוטומציות, טריגרים ותנאים"
  "area:updates|c5def5|עדכונים: update.json, catalog.json והתקנה"
  "area:design|c5def5|שפת העיצוב וסקיצות HTML"
  "area:ci|c5def5|GitHub Actions, Gradle וכלי השחרור"
  "area:docs|c5def5|תיעוד"
  "priority:high|b60205|עדיפות גבוהה"
  "priority:low|c2e0c6|עדיפות נמוכה"
  "breaking|e11d21|שינוי שובר (BREAKING CHANGE)"
  "skip-changelog|fef2c0|שינוי שהמשתמש לא מרגיש: בלי רשומה ב-CHANGELOG.md"
  "good first issue|7057ff|מתאים למי שמתחילים בפרויקט"
  "nlu-miss|f9d0c4|העוזר לא הבין בקשה; הופך לבדיקה במבחן ההבנה"
)

# title|description (docs/roadmap.md, "סקירה")
MILESTONES=(
  "v0.1|יסודות: אפשר להתקין, להגדיר כעוזר, ולבצע פקודות ליבה בעברית מכללים"
  "v0.2|יומיומי: פתקים, תזכורות ורשימות מלאים, כל הווידג'טים והסגנונות, עדכונים מתוך האפליקציה"
  "v0.3|מבין יותר: בקשות מורכבות, אפליקציות מותקנות ו-App Actions, תוכן המסך, הודעות ויומן"
  "v0.4|אוטומציות: \"כש-X תעשה Y\": טריגרים, תנאים, זמני שבת, מסך אוטומציות"
  "v0.5|סביבה: יומן, זמני היום, פעולות ישירות, עורכים ידניים, מסך כישורים והגדרות לפי נושאים"
  "v0.6|מודל: ייבוא מודל הבנה (שלב 2), בדיקת הבנה במכשיר, ויקיפדיה בלי רשת"
  "v0.7|לומד ממני: תיקוני משתמש כדוגמאות, טריגרים מתקדמים, שיתוף חבילות, ומתכנן ניסיוני (שלב 3)"
  "v0.8|ליטוש: נגישות, ביצועים, סוללה, מסך נעילה, טאבלטים"
  "v0.9|מועמד: הקפאת הפורמטים, מסמכי משתמש, בדיקות הגירה"
  "v1.0|יציב: עומד במדדי ההצלחה של החזון (docs/vision.md)"
)

usage() {
  sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'
}

repo=""
dry_run=false
for arg in "$@"; do
  case "$arg" in
    --dry-run) dry_run=true ;;
    -h | --help) usage; exit 0 ;;
    -*) echo "bootstrap.sh: unknown option $arg" >&2; exit 2 ;;
    */*) repo="$arg" ;;
    *) echo "bootstrap.sh: expected OWNER/REPO, got '$arg'" >&2; exit 2 ;;
  esac
done
repo="${repo:-${GITHUB_REPOSITORY:-}}"
if [ -z "$repo" ]; then
  usage >&2
  echo "bootstrap.sh: give OWNER/REPO or set GITHUB_REPOSITORY" >&2
  exit 2
fi

# Percent-encode a label name for the URL path (label names here are ASCII).
urlencode() {
  local s="$1" out="" c i
  for ((i = 0; i < ${#s}; i++)); do
    c="${s:i:1}"
    case "$c" in
      [a-zA-Z0-9.~_-]) out+="$c" ;;
      *) out+="$(printf '%%%02X' "'$c")" ;;
    esac
  done
  printf '%s' "$out"
}

if $dry_run; then
  echo "Dry run for $repo: nothing is sent to GitHub."
  for entry in "${LABELS[@]}"; do
    IFS='|' read -r name color description <<<"$entry"
    echo "label      $name  #$color  $description"
  done
  for entry in "${MILESTONES[@]}"; do
    IFS='|' read -r title description <<<"$entry"
    echo "milestone  $title  $description"
  done
  exit 0
fi

existing_labels="$("$GH" api --paginate "repos/$repo/labels?per_page=100" --jq '.[].name')"
existing_milestones="$("$GH" api --paginate "repos/$repo/milestones?state=all&per_page=100" \
  --jq '.[] | "\(.number)\t\(.title)"')"

for entry in "${LABELS[@]}"; do
  IFS='|' read -r name color description <<<"$entry"
  # Label names are unique regardless of case on GitHub; an existing "Breaking" is renamed to "breaking".
  current="$(grep -ixF -- "$name" <<<"$existing_labels" | head -n 1 || true)"
  if [ -n "$current" ]; then
    "$GH" api --method PATCH "repos/$repo/labels/$(urlencode "$current")" --silent \
      -f "new_name=$name" -f "color=$color" -f "description=$description"
    echo "updated label    $name"
  else
    "$GH" api --method POST "repos/$repo/labels" --silent \
      -f "name=$name" -f "color=$color" -f "description=$description"
    echo "created label    $name"
  fi
done

for entry in "${MILESTONES[@]}"; do
  IFS='|' read -r title description <<<"$entry"
  number="$(awk -F '\t' -v title="$title" '$2 == title { print $1; exit }' <<<"$existing_milestones")"
  if [ -n "$number" ]; then
    "$GH" api --method PATCH "repos/$repo/milestones/$number" --silent -f "description=$description"
    echo "updated milestone $title"
  else
    "$GH" api --method POST "repos/$repo/milestones" --silent -f "title=$title" -f "description=$description"
    echo "created milestone $title"
  fi
done
echo "Done: ${#LABELS[@]} labels and ${#MILESTONES[@]} milestones in $repo."
