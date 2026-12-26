#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
OUT_DIR="$PROJECT_DIR/build/core-test"
ECJ_JAR="${ECJ_JAR:-}"
mkdir -p "$OUT_DIR"

compile() {
  if [[ -n "$ECJ_JAR" && -f "$ECJ_JAR" ]]; then
    java -jar "$ECJ_JAR" -encoding UTF-8 -source 17 -target 17 -d "$OUT_DIR" "$@"
  elif java com.sun.tools.javac.Main --release 17 -version >/dev/null 2>&1; then
    java com.sun.tools.javac.Main -encoding UTF-8 --release 17 -d "$OUT_DIR" "$@"
  else
    # Some slim JDK images omit ct.sym, so --release is unavailable even though
    # the Java 17 language level is supported. Keep local/CI source tests usable.
    java com.sun.tools.javac.Main -encoding UTF-8 -source 17 -target 17 -d "$OUT_DIR" "$@"
  fi
}

compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/Money.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/FinanceRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/DebtLedgerRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/UssdCodes.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/TransactionParser.java" \
  "$PROJECT_DIR/tests/FinanceCoreTest.java"

java -cp "$OUT_DIR" FinanceCoreTest
compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/CategorySuggestionRules.java" \
  "$PROJECT_DIR/tests/CategorySuggestionRulesTest.java"
java -cp "$OUT_DIR" CategorySuggestionRulesTest
compile "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/MonthlySavingsRules.java" \
  "$PROJECT_DIR/tests/MonthlySavingsRulesTest.java"
java -cp "$OUT_DIR" MonthlySavingsRulesTest
compile "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/MonthlyBudgetHistory.java" \
  "$PROJECT_DIR/tests/MonthlyBudgetHistoryTest.java"
java -cp "$OUT_DIR" MonthlyBudgetHistoryTest
compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/FxTransferMath.java" \
  "$PROJECT_DIR/tests/FxTransferMathTest.java"
java -cp "$OUT_DIR" FxTransferMathTest
compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/FinanceRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/DebtLedgerRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/Models.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/SplitDebtRules.java" \
  "$PROJECT_DIR/tests/SplitDebtRulesTest.java"
java -cp "$OUT_DIR" SplitDebtRulesTest

compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/LicenseProtocol.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/BackupCrypto.java" \
  "$PROJECT_DIR/tests/LicenseProtocolTest.java" \
  "$PROJECT_DIR/tests/BackupCryptoTest.java"

java -cp "$OUT_DIR" app.wensarafet.tracker.LicenseProtocolTest
java -cp "$OUT_DIR" app.wensarafet.tracker.BackupCryptoTest
compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/BackupSettingsCodec.java" \
  "$PROJECT_DIR/tests/BackupSettingsCodecTest.java"
java -cp "$OUT_DIR" app.wensarafet.tracker.BackupSettingsCodecTest
compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/BackupCrypto.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/BackupArchiveVerifier.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/BackupArchiveLimits.java" \
  "$PROJECT_DIR/tests/BackupArchiveVerifierTest.java"
java -cp "$OUT_DIR" app.wensarafet.tracker.BackupArchiveVerifierTest
compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/BackupArchiveLimits.java" \
  "$PROJECT_DIR/tests/BackupArchiveLimitsTest.java"
java -cp "$OUT_DIR" app.wensarafet.tracker.BackupArchiveLimitsTest
compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/BackupRestoreStaging.java" \
  "$PROJECT_DIR/tests/BackupRestoreStagingTest.java"
java -cp "$OUT_DIR" app.wensarafet.tracker.BackupRestoreStagingTest
compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/BackupCrypto.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/BackupRestoreAuthentication.java" \
  "$PROJECT_DIR/tests/BackupRestoreAuthenticationTest.java"
java -cp "$OUT_DIR" app.wensarafet.tracker.BackupRestoreAuthenticationTest
python3 "$PROJECT_DIR/tests/debt_migration_audit.py"
python3 "$PROJECT_DIR/tests/fx_migration_audit.py"
python3 "$PROJECT_DIR/tests/category_audit_migration_v10.py"
python3 "$PROJECT_DIR/tests/fx_form_source_contract.py"
python3 "$PROJECT_DIR/tests/wen_200_strict_offline_contract.py"
python3 "$PROJECT_DIR/tests/otp_capture_contract.py"
# Preserve the historical release guard on its exact release tree, then guard 2.2.8.
HISTORICAL_TREE=$(mktemp -d)
git -C "$PROJECT_DIR" worktree add --detach "$HISTORICAL_TREE" e15dc3f2f6648fd49dbf7a37d84cbbed1aa20a43
trap 'git -C "$PROJECT_DIR" worktree remove --force "$HISTORICAL_TREE"' EXIT
python3 "$HISTORICAL_TREE/tests/wen_226_three_fix_contract.py"
git -C "$PROJECT_DIR" worktree remove --force "$HISTORICAL_TREE"
trap - EXIT
python3 "$PROJECT_DIR/tests/wen_monthly_fluid_scope_contract.py"

python3 "$PROJECT_DIR/tests/split_debt_schema_v11.py"

compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/FinanceRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/SimpleUndoRules.java" \
  "$PROJECT_DIR/tests/SimpleUndoRulesTest.java"
java -cp "$OUT_DIR" SimpleUndoRulesTest
python3 "$PROJECT_DIR/tests/simple_delete_undo_v12.py"

python3 "$PROJECT_DIR/tests/finance_delete_cursor_and_category_undo_contract.py"
python3 "$PROJECT_DIR/tests/financial_analytics_contract.py"

python3 "$PROJECT_DIR/tests/motion_accessibility_contract.py"
python3 "$PROJECT_DIR/tests/glass_energy_contract.py"
python3 "$PROJECT_DIR/tests/income_drilldown_contract.py"
python3 "$PROJECT_DIR/tests/reminder_snooze_contract.py"
python3 "$PROJECT_DIR/tests/chart_capture_quality_contract.py"

python3 "$PROJECT_DIR/tests/backup_restore_preflight_contract.py"

python3 "$PROJECT_DIR/tests/batch22_category_budget_icon_contract.py"

python3 "$PROJECT_DIR/tests/original_180_upgrade_contract.py"

python3 "$PROJECT_DIR/tests/upgrade_gate_contract.py"

compile "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/FinanceRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/SimpleTransactionEditRules.java" \
  "$PROJECT_DIR/tests/SimpleTransactionEditRulesTest.java"
java -cp "$OUT_DIR" SimpleTransactionEditRulesTest
python3 "$PROJECT_DIR/tests/simple_manual_edit_contract.py"

python3 "$PROJECT_DIR/tests/budget_notification_contract.py"

python3 "$PROJECT_DIR/tests/reclassification_integrity_contract.py"

python3 "$PROJECT_DIR/tests/reclassification_reference_integrity.py"

compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/FinanceRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/CategoryNamingRules.java" \
  "$PROJECT_DIR/tests/CategoryNamingRulesTest.java"
java -cp "$OUT_DIR" CategoryNamingRulesTest
python3 "$PROJECT_DIR/tests/category_rename_integrity.py"

compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/Money.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/FinanceRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/TransactionSearchRules.java" \
  "$PROJECT_DIR/tests/TransactionSearchRulesTest.java" \
  "$PROJECT_DIR/tests/TransactionSearchDump.java"
java -cp "$OUT_DIR" TransactionSearchRulesTest
python3 "$PROJECT_DIR/tests/transaction_search_sql_contract.py"

compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/Money.java" \
  "$PROJECT_DIR/tests/MoneyParseSafetyTest.java"
java -cp "$OUT_DIR" MoneyParseSafetyTest

python3 "$PROJECT_DIR/tests/release_payload_contract.py"
python3 "$PROJECT_DIR/tests/owner_signing_contract.py"

# Financial Safe Zone: no overdrafts, protected debt ledger origins,
# explicit split provenance and cross-currency transfer routing.
compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/NonNegativeBalanceRules.java" \
  "$PROJECT_DIR/tests/NonNegativeBalanceRulesTest.java"
java -cp "$OUT_DIR" NonNegativeBalanceRulesTest
python3 "$PROJECT_DIR/tests/debt_safe_zone_contract.py"

python3 "$PROJECT_DIR/tests/mixed_currency_transfer_ui_contract.py"
python3 "$PROJECT_DIR/tests/debt_cashflow_integrity_contract.py"
compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/FinanceRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/NonNegativeBalanceRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/BalanceReclassificationRules.java" \
  "$PROJECT_DIR/tests/BalanceReclassificationRulesTest.java"
java -cp "$OUT_DIR" BalanceReclassificationRulesTest
python3 "$PROJECT_DIR/tests/debt_audit_history_contract.py"
python3 "$PROJECT_DIR/tests/captured_import_atomicity_contract.py"
python3 "$PROJECT_DIR/tests/financial_safe_zone_guard.py"

compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/PalestinianMobileNumber.java" \
  "$PROJECT_DIR/tests/PalestinianMobileNumberTest.java"
java -cp "$OUT_DIR" PalestinianMobileNumberTest
python3 "$PROJECT_DIR/tests/widget_contact_picker_contract.py"
python3 "$PROJECT_DIR/tests/transaction_detail_scroll_contract.py"

compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/Money.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/AuditPresentation.java" \
  "$PROJECT_DIR/tests/AuditPresentationTest.java"
java -cp "$OUT_DIR" AuditPresentationTest
python3 "$PROJECT_DIR/tests/audit_ui_and_manual_entry_contract.py"

python3 "$PROJECT_DIR/tests/default_category_ui_contract.py"

python3 "$PROJECT_DIR/tests/legacy_fx_account_recovery_contract.py"

python3 "$PROJECT_DIR/tests/category_monthly_budget_contract.py"

compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/CategorySuggestionRules.java" \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/MerchantNameRules.java" \
  "$PROJECT_DIR/tests/MerchantNameRulesTest.java"
java -cp "$OUT_DIR" MerchantNameRulesTest
python3 "$PROJECT_DIR/tests/merchant_insights_contract.py"

python3 "$PROJECT_DIR/tests/captured_merchant_suggestion_contract.py"

compile \
  "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/NotificationTonePcm.java" \
  "$PROJECT_DIR/tests/NotificationTonePcmTest.java"
java -cp "$OUT_DIR" NotificationTonePcmTest
python3 "$PROJECT_DIR/tests/distinctive_notification_sound_contract.py"

# New per-category display preferences must survive encrypted backup and legacy restores.
python3 "$PROJECT_DIR/tests/new_category_backup_contract.py"

# Analysis checkpoint divides UI periods only. Financial and debt engines stay frozen.
compile "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/CategoryCheckpointRules.java" \
  "$PROJECT_DIR/tests/CategoryCheckpointRulesTest.java"
java -cp "$OUT_DIR" app.wensarafet.tracker.CategoryCheckpointRulesTest
python3 "$PROJECT_DIR/tests/category_checkpoint_contract.py"

# UI-only polish regression: analytics/debt navigation, spacing and collapsed months.
python3 "$PROJECT_DIR/tests/ui_polish_185_contract.py"

# Current owner-approved month and contact rules plus exact-SQL retention/income coverage.
compile "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/CategoryMonthRules.java" \
 "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/PalestinianMobileNumber.java" \
 "$PROJECT_DIR/app/src/main/java/app/wensarafet/tracker/WidgetPhoneSuggestions.java" \
 "$PROJECT_DIR/tests/CategoryMonthRulesTest.java" "$PROJECT_DIR/tests/WidgetPhoneSuggestionsTest.java"
java -cp "$OUT_DIR" app.wensarafet.tracker.CategoryMonthRulesTest
java -cp "$OUT_DIR" app.wensarafet.tracker.WidgetPhoneSuggestionsTest
python3 "$PROJECT_DIR/tests/month_income_retention_contract.py"
HISTORICAL_TREE=$(mktemp -d)
git -C "$PROJECT_DIR" worktree add --detach "$HISTORICAL_TREE" 4babef2a524ee7e75f8dfe4222d1ef18dfaadaff
trap 'git -C "$PROJECT_DIR" worktree remove --force "$HISTORICAL_TREE"' EXIT
python3 "$HISTORICAL_TREE/tests/wen_liquid_232_contract.py"
git -C "$PROJECT_DIR" worktree remove --force "$HISTORICAL_TREE"
trap - EXIT
HISTORICAL_TREE=$(mktemp -d)
git -C "$PROJECT_DIR" worktree add --detach "$HISTORICAL_TREE" 033d6dd75e7741ac65990f2dffe4a2679143dc17
trap 'git -C "$PROJECT_DIR" worktree remove --force "$HISTORICAL_TREE"' EXIT
python3 "$HISTORICAL_TREE/tests/wen_liquid_233_contract.py"
git -C "$PROJECT_DIR" worktree remove --force "$HISTORICAL_TREE"
trap - EXIT
