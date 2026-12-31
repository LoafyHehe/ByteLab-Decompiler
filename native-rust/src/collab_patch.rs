use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LineEditPatch {
    pub patch_id: String,
    pub author_uid: String,
    pub base_revision: u64,
    pub start_line: usize,
    pub delete_line_count: usize,
    pub inserted_lines: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct PatchApplyResult {
    pub merged_content: String,
    pub new_revision: u64,
    pub had_overlap_conflict: bool,
    pub conflict_note: Option<String>,
}

const ROOM_ALPHABET: &[u8] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

/// Generates a deterministic-format shareable room code (`BL-XXXX-XXXX`) from caller entropy.
pub fn format_room_code(seed: u64) -> String {
    let mut s = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
    let mut next_char = || -> char {
        s = s.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
        let idx = ((s >> 32) as usize) % ROOM_ALPHABET.len();
        ROOM_ALPHABET[idx] as char
    };
    let g1: String = (0..4).map(|_| next_char()).collect();
    let g2: String = (0..4).map(|_| next_char()).collect();
    format!("BL-{g1}-{g2}")
}

pub fn compute_line_patch(
    old_text: &str,
    new_text: &str,
    patch_id: &str,
    author_uid: &str,
    base_revision: u64,
) -> Option<LineEditPatch> {
    if old_text == new_text {
        return None;
    }
    let old_lines: Vec<&str> = if old_text.is_empty() {
        Vec::new()
    } else {
        old_text.split('\n').collect()
    };
    let new_lines: Vec<&str> = if new_text.is_empty() {
        Vec::new()
    } else {
        new_text.split('\n').collect()
    };

    let min_len = old_lines.len().min(new_lines.len());
    let mut prefix = 0usize;
    while prefix < min_len && old_lines[prefix] == new_lines[prefix] {
        prefix += 1;
    }

    let mut old_suf = old_lines.len();
    let mut new_suf = new_lines.len();
    while old_suf > prefix && new_suf > prefix && old_lines[old_suf - 1] == new_lines[new_suf - 1] {
        old_suf -= 1;
        new_suf -= 1;
    }

    Some(LineEditPatch {
        patch_id: patch_id.to_string(),
        author_uid: author_uid.to_string(),
        base_revision,
        start_line: prefix,
        delete_line_count: old_suf.saturating_sub(prefix),
        inserted_lines: new_lines[prefix..new_suf].iter().map(|s| (*s).to_string()).collect(),
    })
}

pub fn apply_patch_with_rebase(
    current_content: &str,
    current_revision: u64,
    incoming: &LineEditPatch,
    prior_applied: &[LineEditPatch],
) -> PatchApplyResult {
    let mut adjusted_start = incoming.start_line as isize;
    let mut overlap = false;

    for p in prior_applied.iter().filter(|x| x.base_revision >= incoming.base_revision) {
        let p_start = p.start_line as isize;
        let p_end = p_start + p.delete_line_count as isize;
        let inc_end = adjusted_start + incoming.delete_line_count as isize;
        let delta = p.inserted_lines.len() as isize - p.delete_line_count as isize;

        if p_end <= adjusted_start {
            adjusted_start = (adjusted_start + delta).max(0);
        } else if inc_end <= p_start {
            // strictly before prior patch; no shift
        } else {
            overlap = true;
        }
    }

    let mut lines: Vec<String> = if current_content.is_empty() {
        Vec::new()
    } else {
        current_content.split('\n').map(|s| s.to_string()).collect()
    };

    let safe_start = (adjusted_start.max(0) as usize).min(lines.len());
    let safe_end = (safe_start + incoming.delete_line_count).min(lines.len());

    if overlap {
        let existing: Vec<String> = lines[safe_start..safe_end].to_vec();
        let mut marker = Vec::with_capacity(existing.len() + incoming.inserted_lines.len() + 3);
        marker.push("<<<<<<< LOCAL".to_string());
        marker.extend(existing);
        marker.push("=======".to_string());
        marker.extend(incoming.inserted_lines.iter().cloned());
        marker.push(format!(">>>>>>> {}", incoming.author_uid));
        lines.splice(safe_start..safe_end, marker);
        return PatchApplyResult {
            merged_content: lines.join("\n"),
            new_revision: current_revision + 1,
            had_overlap_conflict: true,
            conflict_note: Some(format!(
                "Overlapping edit near line {}; conflict markers inserted.",
                safe_start + 1
            )),
        };
    }

    lines.splice(safe_start..safe_end, incoming.inserted_lines.iter().cloned());
    PatchApplyResult {
        merged_content: lines.join("\n"),
        new_revision: current_revision + 1,
        had_overlap_conflict: false,
        conflict_note: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rebases_non_overlapping_and_flags_conflict() {
        let base = "line1\nline2\nline3\nline4";
        let after_a = "hdr1\nhdr2\nline1\nline2\nline3\nline4";
        let pa = compute_line_patch(base, after_a, "pA", "userA", 1).unwrap();
        let after_b = "line1\nline2\nline3\nline4_edit";
        let pb = compute_line_patch(base, after_b, "pB", "userB", 1).unwrap();

        let res = apply_patch_with_rebase(after_a, 2, &pb, &[pa]);
        assert!(!res.had_overlap_conflict);
        assert_eq!(res.merged_content, "hdr1\nhdr2\nline1\nline2\nline3\nline4_edit");

        let b2 = "a\nb\nc";
        let a2 = "a\nbA\nc";
        let pa2 = compute_line_patch(b2, a2, "p1", "uA", 1).unwrap();
        let pb2 = compute_line_patch(b2, "a\nbB\nc", "p2", "uB", 1).unwrap();
        let conflict = apply_patch_with_rebase(a2, 2, &pb2, &[pa2]);
        assert!(conflict.had_overlap_conflict);
        assert!(conflict.merged_content.contains("<<<<<<< LOCAL"));
    }
}
