# ByteLab Benchmark Report

- Blood version: `blood 0.0.28 (#de7e0ab5, store vintage #b6a0044a)`
- Target file: `synthetic-only`

| Benchmark | Status | Elapsed (ms) |
| --- | --- | ---: |
| `blood_check` | ok | 170 |
| `blood_test` | failed | 5497 |
| `blood_run` | failed | 271 |

## Failure Log: `blood_test`

```text
query-v2 test scope=workspace
bytelab.run_synthetic_scan is deterministic (depth 0, Direct) native
  fail cases=1: blood trap: integer_overflow in bytelab:bytelab.lcg_next at src/main.blood:60
backtrace:
  #0 bytelab_bytelab.lcg_next (0x564810abdec3)
  #1 bytelab_bytelab.run_synthetic_scan (0x564810abdfa4)
  #2 bytelab_bytelab.run_synthetic_scan_is_deterministic (0x564810abe075)
  #3 entry.report (0x564810ac9860)
  #4 main (0x564810ac9c78)
  #5 0x7ff59522a8c0
  #6 0x7ff59522a9d7
  #7 _start (0x564810ab7aa4)

  rerun: blood test 'bytelab.run_synthetic_scan is deterministic' --engine native
tests_fuzz.property fuzz: bounded slice invariant holds over 1024 inputs (depth 0, Direct) native
  fail cases=1: blood trap: integer_overflow in bytelab:tests_fuzz.fuzz_lcg at src/tests_fuzz.blood:7
backtrace:
  #0 bytelab_tests_fuzz.fuzz_lcg (0x55a3f4cb5003)
  #1 bytelab_tests_fuzz.prop_guard_slice_in_bounds (0x55a3f4cb50b2)
  #2 bytelab_tests_fuzz.property_fuzz__bounded_slice_invariant_holds_ (0x55a3f4cb55b8)
  #3 entry.report (0x55a3f4cb68da)
  #4 main (0x55a3f4cb6c78)
  #5 0x7fb9a042a8c0
  #6 0x7fb9a042a9d7
  #7 _start (0x55a3f4ca4aa4)

  rerun: blood test 'tests_fuzz.property fuzz: bounded slice invariant holds over 1024 inputs' --engine native
tests_fuzz.property fuzz: static rule risk score never exceeds 100 (depth 0, Direct) native
  fail cases=1: blood trap: integer_overflow in bytelab:tests_fuzz.fuzz_lcg at src/tests_fuzz.blood:7
backtrace:
  #0 bytelab_tests_fuzz.fuzz_lcg (0x5635c67bb003)
  #1 bytelab_tests_fuzz.prop_risk_score_bounded (0x5635c67bb432)
  #2 bytelab_tests_fuzz.property_fuzz__static_rule_risk_score_never_e (0x5635c67bb698)
  #3 entry.report (0x5635c67bc8e1)
  #4 main (0x5635c67bcc78)
  #5 0x7fbbede2a8c0
  #6 0x7fbbede2a9d7
  #7 _start (0x5635c67aaaa4)

  rerun: blood test 'tests_fuzz.property fuzz: static rule risk score never exceeds 100' --engine native
listed=0 picked=21 executed=21 passed=18 failed=3 skipped=0 refused=0
```

## Failure Log: `blood_run`

```text
blood trap: integer_overflow in bytelab:bytelab.lcg_next at src/main.blood:60
backtrace:
  #0 bytelab_bytelab.lcg_next (0x5654734e6c83)
  #1 bytelab_bytelab.run_synthetic_scan (0x5654734e7a24)
  #2 bytelab_bytelab.main (0x5654734e6d1d)
  #3 main (0x5654734e7ffd)
  #4 0x7f2fbac2a8c0
  #5 0x7f2fbac2a9d7
  #6 _start (0x5654734e2ce4)
```
