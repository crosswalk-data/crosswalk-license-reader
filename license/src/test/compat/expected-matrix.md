| golden file | check | clock | machine | 9.4.0.0-349 | 1.0.0 | 1.1.0 | 2.0.0 | 2.1.0 | staging-trial-qa | 9.4-branch | 10.1-branch | PR-153 | v4-final | library |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| v1-key.txt | verify | T | golden | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated |
| v1-key.txt | entitlement | T | golden | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v1-perpetual-key.txt | entitlement | T | golden | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v2-key.txt | entitlement | T | golden | refused: v2 | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v3-trial-key.txt | verify | T | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | key ok, not activated | key ok, not activated | refused: v3 | key ok, not activated | key ok, not activated | key ok, not activated |
| v3-trial-key.txt | entitlement | T | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | ok | ok | refused: v3 | ok | ok | ok |
| v2-bad-signature-key.txt | entitlement | T | golden | refused: v2 | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature |
| v9-unknown-version-key.txt | entitlement | T | golden | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 |
| v1-bound.helixact | verify | T | golden | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v1-bound.helixact | verify | T | other | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine |
| v1-unbound.helixact | verify | T | golden | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v1-unbound.helixact | verify | T | other | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v1-perpetual-bound.helixact | verify | T | golden | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v2-bound.helixact | verify | T | golden | refused: v2 | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v2-bound.helixact | verify | T | other | refused: v2 | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine |
| v2-unbound.helixact | verify | T | golden | refused: v2 | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v3-trial-bound.helixact | verify | T | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | ok | ok | refused: v3 | ok | ok | ok |
| v3-trial-bound.helixact | verify | T+19d | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | ok | ok | refused: v3 | ok | ok | ok |
| v3-trial-bound.helixact | verify | T+20d | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | expired | expired | refused: v3 | expired | expired | expired |
| v3-trial-unbound.helixact | verify | T | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | ok | ok | refused: v3 | ok | ok | ok |
| v3-trial-ended-bound.helixact | verify | T | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | expired | expired | refused: v3 | expired | expired | expired |
| v1-expired-unbound.helixact | verify | T | golden | expired | expired | expired | expired | expired | expired | expired | expired | expired | expired | expired |
| v1-grace-unbound.helixact | verify | T | golden | expired | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 |
| v1-grace-unbound.helixact | verify | T+8d | golden | expired | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 |
| v1-grace-unbound.helixact | verify | T+9d | golden | expired | expired | expired | expired | expired | expired | expired | expired | expired | expired | expired |
| v2-grace-bound.helixact | verify | T | golden | refused: v2 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 |
| v1-bad-signature-bound.helixact | verify | T | golden | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature |
| v1-key.request | decode | T | golden | read | read | read | read | read | read | read | read | read | read | read |
| v1-bound.release | decode | T | golden | read | read | read | read | read | read | read | read | read | read | read |
| v4-pdi-key.txt | verify | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | key ok, not activated | key ok, not activated | key ok, not activated |
| v4-pdi-key.txt | entitlement | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | ok | ok | ok |
| v4-pdi-bound.helixact | verify | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | ok | ok | ok |
| v4-pdi-bound.helixact | verify | T | other | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | wrong machine | wrong machine | wrong machine |
| v4-pdi-bound.helixact | grants | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | pdi.core ok, plugin.example ok | pdi.core ok, plugin.example ok | pdi.core ok, plugin.example ok |
| v4-helix-key.txt | entitlement | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | ok | ok | ok |
| v4-helix-unbound.helixact | verify | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | ok | ok | ok |
| v4-helix-unbound.helixact | verify | T | other | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | ok | ok | ok |
| v4-helix-unbound.helixact | grants | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | helix.core ok, helix.studio-reporting ok, plugin.example ok | helix.core ok, helix.studio-reporting ok, plugin.example ok | helix.core ok, helix.studio-reporting ok, plugin.example ok |
| v4-grace-unbound.helixact | verify | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 |
| v4-grace-unbound.helixact | grants | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | pdi.core grace, plugin.example grace, plugin.short entitlement expired | pdi.core grace, plugin.example grace, plugin.short entitlement expired | pdi.core grace, plugin.example grace, plugin.short entitlement expired |
| v4-grace-unbound.helixact | verify | T+9d | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | expired | expired | expired |
| v4-trial-key.txt | verify | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | key ok, not activated | key ok, not activated | key ok, not activated |
| v4-trial-key.txt | entitlement | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | ok | ok | ok |
| v4-trial-unbound.helixact | verify | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | ok | ok | ok |
| v4-trial-unbound.helixact | grants | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | helix.core ok, plugin.example ok | helix.core ok, plugin.example ok | helix.core ok, plugin.example ok |
| v4-trial-unbound.helixact | verify | T+20d | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | expired | expired | expired |
| v4-bad-signature-key.txt | entitlement | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | bad signature | bad signature | bad signature |
| v4-unknown-key-key.txt | entitlement | T | golden | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | refused: v4 | unknown key | unknown key | unknown key |
