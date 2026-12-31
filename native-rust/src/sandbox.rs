use serde::Serialize;

#[derive(Debug, Clone, Copy, Serialize, PartialEq, Eq)]
pub enum SandboxViolation {
    Safe,
    PathTraversal,
    BudgetExceeded,
    DepthLimitReached,
    ExpansionRatioExceeded,
}

#[derive(Debug, Clone, Copy, Serialize)]
pub struct ScanBudget {
    pub max_file_bytes: u64,
    pub max_archive_entries: u64,
    pub max_depth: u32,
    pub max_expansion_ratio: u64,
    pub chunk_bytes: u64,
}

impl Default for ScanBudget {
    fn default() -> Self {
        Self {
            max_file_bytes: 128 * 1024 * 1024,
            max_archive_entries: 65_536,
            max_depth: 16,
            max_expansion_ratio: 100,
            chunk_bytes: 64 * 1024,
        }
    }
}

#[derive(Debug, Clone, Copy, Serialize, PartialEq, Eq)]
pub struct GuardedSlice {
    pub offset: usize,
    pub length: usize,
    pub total_size: usize,
    pub is_truncated: bool,
}

pub fn guard_slice(offset: usize, requested: usize, total_size: usize) -> GuardedSlice {
    if offset >= total_size {
        return GuardedSlice {
            offset: total_size,
            length: 0,
            total_size,
            is_truncated: true,
        };
    }
    let avail = total_size - offset;
    if requested > avail {
        return GuardedSlice {
            offset,
            length: avail,
            total_size,
            is_truncated: true,
        };
    }
    GuardedSlice {
        offset,
        length: requested,
        total_size,
        is_truncated: false,
    }
}

pub fn is_safe_relative_path(path: &str) -> bool {
    if path.is_empty() || path.starts_with('/') || path.starts_with('\\') || path.contains('\0') {
        return false;
    }
    if path.len() >= 2 && path.as_bytes()[1] == b':' {
        return false;
    }
    for part in path.split(['/', '\\']) {
        if part == ".." {
            return false;
        }
    }
    true
}

pub fn validate_archive_entry(
    entry_path: &str,
    compressed_bytes: u64,
    uncompressed_bytes: u64,
    depth: u32,
    budget: &ScanBudget,
) -> SandboxViolation {
    if !is_safe_relative_path(entry_path) {
        return SandboxViolation::PathTraversal;
    }
    if depth > budget.max_depth {
        return SandboxViolation::DepthLimitReached;
    }
    if uncompressed_bytes > budget.max_file_bytes {
        return SandboxViolation::BudgetExceeded;
    }
    if compressed_bytes > 0 && uncompressed_bytes / compressed_bytes > budget.max_expansion_ratio {
        return SandboxViolation::ExpansionRatioExceeded;
    }
    SandboxViolation::Safe
}

pub fn window_count(total_size: u64, chunk_bytes: u64) -> u64 {
    if total_size == 0 || chunk_bytes == 0 {
        return 0;
    }
    total_size.div_ceil(chunk_bytes)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn enforces_bounds_and_path_traversal() {
        let b = ScanBudget::default();
        assert_eq!(
            validate_archive_entry("res/values/strings.xml", 500, 1200, 2, &b),
            SandboxViolation::Safe
        );
        assert_eq!(
            validate_archive_entry("../evil.so", 10, 20, 1, &b),
            SandboxViolation::PathTraversal
        );
        assert_eq!(
            validate_archive_entry("bomb.bin", 100, 50_000, 1, &b),
            SandboxViolation::ExpansionRatioExceeded
        );
        let sl = guard_slice(100, 50, 120);
        assert_eq!(sl.length, 20);
        assert!(sl.is_truncated);
        assert_eq!(window_count(131_073, 65_536), 3);
    }
}
