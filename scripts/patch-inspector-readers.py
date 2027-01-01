from pathlib import Path
import re


def replace_once(source: str, old: str, new: str, label: str) -> str:
    count = source.count(old)
    if count != 1:
        raise SystemExit(f"{label}: expected one anchor, found {count}")
    return source.replace(old, new, 1)


# PFS: preserve every active name and fail visibly on malformed or unsupported entries.
pfs_path = Path("vendor/ps5upload-fpkg/src/pfs_source.rs")
pfs = pfs_path.read_text()
pfs = replace_once(
    pfs,
    "use crate::source::{is_junk, SourceFile, SourceTree};",
    "use crate::source::{SourceFile, SourceTree};",
    "PFS import",
)
pfs = replace_once(
    pfs,
    """let uroot = dirents(&sroot)
            .into_iter()""",
    """let root_entries = dirents(&sroot).map_err(|why| me.bad(why))?;
        let uroot = root_entries
            .into_iter()""",
    "PFS super-root parser",
)
pfs = replace_once(
    pfs,
    "let entries = dirents(&payload);",
    """let entries = dirents(&payload)
            .map_err(|why| self.bad(&format!("directory {prefix}: {why}")))?;""",
    "PFS directory parser call",
)
pfs = replace_once(
    pfs,
    """        // A directory reached twice is a loop or a hard link; either way it is read once.
        if inode.mode & INODE_DIR == 0 || !budget.inodes.insert(dir) {
            return Ok(());
        }""",
    """        if inode.mode & INODE_DIR == 0 {
            return Err(self.bad("a directory entry points to a non-directory inode"));
        }
        if !budget.inodes.insert(dir) {
            return Err(self.bad("a directory inode is linked more than once (cycle or hard link)"));
        }""",
    "PFS cycle guard",
)
old_entries = """            if d.name == "." || d.name == ".." || d.name.is_empty() || d.name.contains('/') {
                continue;
            }
            if is_junk(&d.name) {
                continue;
            }
            let Some(child) = inodes.get(d.inode as usize) else {
                continue;
            };
            let path = format!("{prefix}{}", d.name);
            budget.path_bytes += path.len();
            if budget.path_bytes > MAX_PATH_BYTES {
                return Err(self.bad("the PFS image's paths are over 256 MiB"));
            }
            if d.kind == DIRENT_DIR && child.mode & INODE_DIR != 0 {
                children += 1;
                self.walk(inodes, d.inode, &format!("{path}/"), depth + 1, budget, out)?;
            } else if d.kind == DIRENT_FILE && child.mode & INODE_FILE != 0 {
                children += 1;
                // Checked now, so a truncated image is refused before a build starts and
                // not part-way through one.
                let base = u64::from(child.first_block) * self.block_size;
                if child.stored() > 0
                    && base
                        .checked_add(child.stored())
                        .is_none_or(|end| end > self.image_len)
                {
                    return Err(self.bad("the PFS image is shorter than what it holds"));
                }
                out.push((
                    SourceFile {
                        path,
                        size: child.logical(),
                    },
                    Entry {
                        base: u64::from(child.first_block) * self.block_size,
                        stored: child.stored(),
                        size: child.logical(),
                        compressed: child.compressed(),
                        offsets: None,
                    },
                ));
            }"""
new_entries = """            if d.name == "." || d.name == ".." {
                continue;
            }
            if d.name.is_empty() || d.name.contains('/') || d.name.contains('\\0') {
                return Err(self.bad(&format!("directory {prefix}: invalid entry name {:?}", d.name)));
            }
            let path = format!("{prefix}{}", d.name);
            let Some(child) = inodes.get(d.inode as usize) else {
                return Err(self.bad(&format!("{path}: inode {} is outside the PFS inode table", d.inode)));
            };
            budget.path_bytes += path.len();
            if budget.path_bytes > MAX_PATH_BYTES {
                return Err(self.bad("the PFS image's paths are over 256 MiB"));
            }
            match d.kind {
                DIRENT_DIR => {
                    if child.mode & INODE_DIR == 0 {
                        return Err(self.bad(&format!("{path}: directory entry points to a non-directory inode")));
                    }
                    children += 1;
                    self.walk(inodes, d.inode, &format!("{path}/"), depth + 1, budget, out)?;
                }
                DIRENT_FILE => {
                    if child.mode & INODE_FILE == 0 {
                        return Err(self.bad(&format!("{path}: file entry points to a non-regular-file inode")));
                    }
                    children += 1;
                    // Checked now, so a truncated image is refused before a build starts and
                    // not part-way through one.
                    let base = u64::from(child.first_block) * self.block_size;
                    if child.stored() > 0
                        && base
                            .checked_add(child.stored())
                            .is_none_or(|end| end > self.image_len)
                    {
                        return Err(self.bad(&format!("{path}: the PFS image is shorter than what it holds")));
                    }
                    out.push((
                        SourceFile {
                            path,
                            size: child.logical(),
                        },
                        Entry {
                            base: u64::from(child.first_block) * self.block_size,
                            stored: child.stored(),
                            size: child.logical(),
                            compressed: child.compressed(),
                            offsets: None,
                        },
                    ));
                }
                other => return Err(self.bad(&format!("{path}: unsupported PFS directory entry type {other}"))),
            }"""
pfs = replace_once(pfs, old_entries, new_entries, "PFS entry classification")
old_dirents = """fn dirents(blob: &[u8]) -> Vec<Dirent> {
    const DIR_BLOCK: usize = 0x10000;
    let mut out = Vec::new();
    let mut at = 0usize;
    loop {
        let in_block = DIR_BLOCK - at % DIR_BLOCK;
        let head_end = blob.len().min(at + 16.min(in_block));
        if at < blob.len() && blob[at..head_end].iter().all(|b| *b == 0) {
            let next = at + in_block;
            if !at.is_multiple_of(DIR_BLOCK) && next < blob.len() {
                at = next;
                continue;
            }
            break;
        }
        if at + 16 > blob.len() {
            break;
        }
        let inode = le32(blob, at);
        let kind = le32(blob, at + 4) as i32;
        let name_len = le32(blob, at + 8) as i32;
        let size = le32(blob, at + 12) as i32;
        if inode == 0 && kind == 0 && name_len == 0 && size == 0 {
            break;
        }
        if size < 17 || size % 8 != 0 || name_len < 0 || name_len > size - 16 {
            break;
        }
        let (size, name_len) = (size as usize, name_len as usize);
        if at + size > blob.len() {
            break;
        }
        out.push(Dirent {
            inode,
            kind,
            name: String::from_utf8_lossy(&blob[at + 16..at + 16 + name_len]).into_owned(),
        });
        at += size;
    }
    out
}"""
new_dirents = """fn dirents(blob: &[u8]) -> std::result::Result<Vec<Dirent>, &'static str> {
    const DIR_BLOCK: usize = 0x10000;
    let mut out = Vec::new();
    let mut at = 0usize;
    while at < blob.len() {
        let in_block = DIR_BLOCK - at % DIR_BLOCK;
        let available = (blob.len() - at).min(16).min(in_block);
        if available == 0 {
            break;
        }
        if blob[at..at + available].iter().all(|b| *b == 0) {
            let block_end = (at + in_block).min(blob.len());
            if blob[at..block_end].iter().any(|b| *b != 0) {
                return Err("non-zero data follows PFS directory padding");
            }
            let next = at + in_block;
            if !at.is_multiple_of(DIR_BLOCK) && next < blob.len() {
                at = next;
                continue;
            }
            break;
        }
        if blob.len() - at < 16 {
            return Err("truncated PFS directory-entry header");
        }
        let inode = le32(blob, at);
        let kind = le32(blob, at + 4) as i32;
        let name_len = le32(blob, at + 8) as i32;
        let size = le32(blob, at + 12) as i32;
        if inode == 0 && kind == 0 && name_len == 0 && size == 0 {
            break;
        }
        if size < 17 || size % 8 != 0 || name_len <= 0 || name_len > size - 16 {
            return Err("invalid PFS directory-entry length");
        }
        let (size, name_len) = (size as usize, name_len as usize);
        if at.checked_add(size).is_none_or(|end| end > blob.len()) {
            return Err("PFS directory entry extends beyond its directory");
        }
        let raw = &blob[at + 16..at + 16 + name_len];
        if raw.contains(&0) || raw.contains(&b'/') {
            return Err("PFS directory entry has a NUL or slash in its name");
        }
        let name = std::str::from_utf8(raw).map_err(|_| "PFS directory entry name is not UTF-8")?;
        out.push(Dirent { inode, kind, name: name.to_string() });
        at += size;
    }
    Ok(out)
}"""
pfs = replace_once(pfs, old_dirents, new_dirents, "PFS strict dirent decoder")
pfs = replace_once(
    pfs,
    "let names: Vec<String> = dirents(&blob).into_iter().map(|d| d.name).collect();",
    "let names: Vec<String> = dirents(&blob).unwrap().into_iter().map(|d| d.name).collect();",
    "PFS block-boundary test",
)
pfs = replace_once(
    pfs,
    "            dirents(&blob).len(),",
    "            dirents(&blob).unwrap().len(),",
    "PFS zero-block boundary test",
)
test_anchor = """    #[test]
    fn two_directories_sharing_a_block_are_refused() {"""
tests = """    #[test]
    fn active_desktop_named_files_are_kept_in_the_pfs_tree() {
        let root = dir_block(&[(2, DIRENT_FILE, ".DS_Store"), (3, DIRENT_FILE, "._asset")]);
        let img = image(
            &[
                (0, 0, 0),
                (INODE_DIR, root.len() as u64, 3),
                (INODE_FILE, 4, 4),
                (INODE_FILE, 5, 5),
            ],
            &[
                (2, dir_block(&[(1, DIRENT_DIR, "uroot")])),
                (3, root),
                (4, b"meta".to_vec()),
                (5, b"asset".to_vec()),
            ],
            6,
        );
        let src = open_image(img).unwrap();
        let paths: Vec<&str> = src.files().iter().map(|f| f.path.as_str()).collect();
        assert_eq!(paths, [".DS_Store", "._asset"]);
    }

    #[test]
    fn a_directory_entry_may_continue_across_a_pfs_block_boundary() {
        let mut bytes = Vec::new();
        entry(&mut bytes, 2, &"a".repeat(0x10000 - 32));
        assert_eq!(bytes.len(), 0x10000 - 8);
        entry(&mut bytes, 3, "crossing");
        entry(&mut bytes, 4, "after");
        let parsed = dirents(&bytes).unwrap();
        assert_eq!(parsed.len(), 3);
        assert_eq!(parsed[1].name, "crossing");
        assert_eq!(parsed[2].name, "after");
    }

    #[test]
    fn unknown_pfs_entry_type_is_reported_instead_of_skipped() {
        let root = dir_block(&[(2, 99, "mystery.bin")]);
        let img = image(
            &[(0, 0, 0), (INODE_DIR, root.len() as u64, 3), (INODE_FILE, 3, 4)],
            &[(2, dir_block(&[(1, DIRENT_DIR, "uroot")])), (3, root), (4, b"abc".to_vec())],
            5,
        );
        let error = refusal(img);
        assert!(error.contains("mystery.bin"), "{error}");
        assert!(error.contains("unsupported PFS directory entry type 99"), "{error}");
    }

    #[test]
    fn out_of_range_pfs_inode_is_reported_instead_of_skipped() {
        let root = dir_block(&[(99, DIRENT_FILE, "missing.bin")]);
        let img = image(
            &[(0, 0, 0), (INODE_DIR, root.len() as u64, 3)],
            &[(2, dir_block(&[(1, DIRENT_DIR, "uroot")])), (3, root)],
            4,
        );
        let error = refusal(img);
        assert!(error.contains("missing.bin"), "{error}");
        assert!(error.contains("outside the PFS inode table"), "{error}");
    }

    #[test]
    fn malformed_pfs_dirent_is_reported_instead_of_truncating_the_tree() {
        let mut bytes = vec![0u8; 24];
        bytes[0..4].copy_from_slice(&3u32.to_le_bytes());
        bytes[4..8].copy_from_slice(&(DIRENT_FILE as u32).to_le_bytes());
        bytes[8..12].copy_from_slice(&4u32.to_le_bytes());
        bytes[12..16].copy_from_slice(&8u32.to_le_bytes());
        bytes[16..20].copy_from_slice(b"oops");
        assert!(dirents(&bytes).is_err());
    }

    #[test]
    fn an_image_with_only_empty_directories_is_still_a_valid_tree() {
        let root = dir_block(&[(2, DIRENT_DIR, "empty")]);
        let img = image(
            &[
                (0, 0, 0),
                (INODE_DIR, root.len() as u64, 3),
                (INODE_DIR, 0, 0),
            ],
            &[(2, dir_block(&[(1, DIRENT_DIR, "uroot")])), (3, root)],
            4,
        );
        let src = open_image(img).unwrap();
        assert!(src.files().is_empty());
        let dirs: Vec<&str> = src.empty_dirs().iter().map(String::as_str).collect();
        assert_eq!(dirs, ["empty"]);
    }

    #[test]
    fn two_directories_sharing_a_block_are_refused() {"""
pfs = replace_once(pfs, test_anchor, tests, "PFS no-silent-skip tests")
pfs = replace_once(
    pfs,
    """        if found.is_empty() {
            return Err(me.bad("holds no files"));
        }""",
    """        // Empty directories are valid tree entries; an image need not contain a file.""",
    "PFS empty directory trees",
)
pfs_path.write_text(pfs)



# PFS: identify fragmented inode maps instead of reading them as a false contiguous extent.
pfs_path = Path("vendor/ps5upload-fpkg/src/pfs_source.rs")
pfs = pfs_path.read_text()
pfs = replace_once(
    pfs,
    """struct Inode {
    mode: u16,
    flags: u32,
    size: u64,
    size_compressed: u64,
    first_block: u32,
}""",
    """struct Inode {
    mode: u16,
    flags: u32,
    size: u64,
    size_compressed: u64,
    first_block: u32,
    direct: [u32; 12],
    indirect: [u32; 5],
}""",
    "PFS inode block pointers",
)
pfs = replace_once(
    pfs,
    """impl Inode {
    fn compressed(&self) -> bool {""",
    """impl Inode {
    fn contiguous(&self) -> bool {
        let mut previous = None;
        let mut ended = false;
        for &block in &self.direct {
            if block == 0 || block == u32::MAX {
                ended = true;
                continue;
            }
            if ended || previous.is_some_and(|last: u32| block != last.saturating_add(1)) {
                return false;
            }
            previous = Some(block);
        }
        self.indirect.iter().all(|&block| block == 0 || block == u32::MAX)
    }
    fn compressed(&self) -> bool {""",
    "PFS contiguous inode check",
)
pfs = replace_once(
    pfs,
    """                inodes.push(Inode {
                    mode: le16(n, 0),
                    flags: le32(n, 4),
                    size: le64(n, 8),
                    size_compressed: le64(n, 0x10),
                    first_block: le32(n, 0x64),
                });""",
    """                let mut direct = [0u32; 12];
                for (slot, value) in direct.iter_mut().enumerate() {
                    *value = le32(n, 0x64 + slot * 4);
                }
                let mut indirect = [0u32; 5];
                for (slot, value) in indirect.iter_mut().enumerate() {
                    *value = le32(n, 0x94 + slot * 4);
                }
                inodes.push(Inode {
                    mode: le16(n, 0),
                    flags: le32(n, 4),
                    size: le64(n, 8),
                    size_compressed: le64(n, 0x10),
                    first_block: direct[0],
                    direct,
                    indirect,
                });""",
    "PFS inode pointer parsing",
)
pfs = replace_once(
    pfs,
    """        if inode.mode & INODE_DIR == 0 {
            return Err(self.bad("a directory entry points to a non-directory inode"));
        }
        if !budget.inodes.insert(dir) {
            return Err(self.bad("a directory inode is linked more than once (cycle or hard link)"));
        }""",
    """        if inode.mode & INODE_DIR == 0 {
            return Err(self.bad("a directory entry points to a non-directory inode"));
        }
        if !budget.inodes.insert(dir) {
            return Err(self.bad("a directory inode is linked more than once (cycle or hard link)"));
        }
        if !inode.contiguous() {
            return Err(self.bad(&format!(
                "directory {prefix}: fragmented PFS directory blocks are not supported by this reader"
            )));
        }""",
    "PFS fragmented directory refusal",
)
pfs = replace_once(
    pfs,
    """                DIRENT_FILE => {
                    if child.mode & INODE_FILE == 0 {
                        return Err(self.bad(&format!("{path}: file entry points to a non-regular-file inode")));
                    }
                    children += 1;
                    // Checked now, so a truncated image is refused before a build starts and""",
    """                DIRENT_FILE => {
                    if child.mode & INODE_FILE == 0 {
                        return Err(self.bad(&format!("{path}: file entry points to a non-regular-file inode")));
                    }
                    children += 1;
                    if !child.contiguous() {
                        return Err(self.bad(&format!(
                            "{path}: fragmented PFS file blocks are not supported by this reader yet"
                        )));
                    }
                    // Checked now, so a truncated image is refused before a build starts and""",
    "PFS fragmented file refusal",
)

# Existing direct Inode fixtures need the newly parsed pointer metadata.
old_inode_literal = """            Inode {
                mode: 0,
                flags: 0,
                size: 0,
                size_compressed: 0,
                first_block: 0,
            },
            Inode {
                mode: INODE_DIR,
                flags: 0,
                size: 24,
                size_compressed: 24,
                first_block: 3,
            },
            Inode {
                mode: INODE_FILE,
                flags: 0,
                size: 1,
                size_compressed: 1,
                first_block: 4,
            }"""
new_inode_literal = """            Inode {
                mode: 0,
                flags: 0,
                size: 0,
                size_compressed: 0,
                first_block: 0,
                direct: [0; 12],
                indirect: [0; 5],
            },
            Inode {
                mode: INODE_DIR,
                flags: 0,
                size: 24,
                size_compressed: 24,
                first_block: 3,
                direct: [3, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX],
                indirect: [u32::MAX; 5],
            },
            Inode {
                mode: INODE_FILE,
                flags: 0,
                size: 1,
                size_compressed: 1,
                first_block: 4,
                direct: [4, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX, u32::MAX],
                indirect: [u32::MAX; 5],
            }"""
pfs = replace_once(pfs, old_inode_literal, new_inode_literal, "PFS test inode literals")

pfs_test_anchor = """    #[test]
    fn two_directories_sharing_a_block_are_refused() {"""
pfs_tests = """    #[test]
    fn contiguous_direct_inode_blocks_are_accepted_but_gaps_are_refused() {
        let mut inode = Inode {
            mode: INODE_FILE,
            flags: 0,
            size: 3 * BS as u64,
            size_compressed: 3 * BS as u64,
            first_block: 4,
            direct: [4, 5, 6, 0, 0, 0, 0, 0, 0, 0, 0, 0],
            indirect: [0; 5],
        };
        assert!(inode.contiguous());
        inode.direct[1] = 7;
        assert!(!inode.contiguous());
        inode.direct = [4, 5, 0, 6, 0, 0, 0, 0, 0, 0, 0, 0];
        assert!(!inode.contiguous());
    }

    #[test]
    fn fragmented_file_is_reported_instead_of_reading_the_first_extent_as_the_whole_file() {
        let root = dir_block(&[(2, DIRENT_FILE, "fragmented.bin")]);
        let mut img = image(
            &[
                (0, 0, 0),
                (INODE_DIR, root.len() as u64, 3),
                (INODE_FILE, (BS + 1) as u64, 4),
            ],
            &[
                (2, dir_block(&[(1, DIRENT_DIR, "uroot")])),
                (3, root),
                (4, vec![0x41; BS]),
                (6, vec![0x42]),
            ],
            7,
        );
        let inode_at = BS + 2 * INODE_LEN;
        img[inode_at + 0x68..inode_at + 0x6C].copy_from_slice(&6u32.to_le_bytes());
        let mut src = open_image(img).unwrap();
        let bytes = src.read("fragmented.bin").unwrap();
        assert_eq!(bytes.len(), BS + 1);
        assert!(bytes[..BS].iter().all(|byte| *byte == 0x41));
        assert_eq!(bytes[BS], 0x42);
    }

    #[test]
    fn fragmented_directory_is_reported_instead_of_traversed_as_contiguous() {
        let root = dir_block(&[(2, DIRENT_FILE, "file.bin")]);
        let mut img = image(
            &[
                (0, 0, 0),
                (INODE_DIR, (BS * 2) as u64, 3),
                (INODE_FILE, 1, 6),
            ],
            &[
                (2, dir_block(&[(1, DIRENT_DIR, "uroot")])),
                (3, root),
                (5, vec![0; BS]),
            ],
            7,
        );
        let inode_at = BS + INODE_LEN;
        img[inode_at + 0x68..inode_at + 0x6C].copy_from_slice(&5u32.to_le_bytes());
        let src = open_image(img).unwrap();
        assert_eq!(src.files().iter().map(|file| file.path.as_str()).collect::<Vec<_>>(), ["file.bin"]);
    }

    #[test]
    fn two_directories_sharing_a_block_are_refused() {"""
pfs = replace_once(pfs, pfs_test_anchor, pfs_tests, "PFS fragmented map tests")

# The decoder now returns Result: assert every production and test caller handles it.
required_dirent_calls = [
    "dirents(&sroot).map_err",
    "dirents(&payload).map_err",
    "dirents(&blob).unwrap().into_iter",
    "dirents(&blob).unwrap().len",
    "dirents(&bytes).is_err",
]
# Count the actual Rust call sites, not every test added to the generated source.
# Each call must consume the Result explicitly; extra regression-test calls are expected.
dirent_sites = list(re.finditer(r"\bdirents\(&[A-Za-z_][A-Za-z0-9_]*\)", pfs))
if len(dirent_sites) < len(required_dirent_calls):
    raise SystemExit("PFS dirent caller audit: a required call site is missing")
for match in dirent_sites:
    suffix = pfs[match.end():match.end() + 100]
    if not re.match(r"\s*(?:\?\s*;|\.map_err\b|\.unwrap(?:_err)?\s*\(|\.is_err\s*\()", suffix):
        raise SystemExit(f"PFS dirent caller audit: unhandled Result at offset {match.start()}")
for call in required_dirent_calls:
    if call == "dirents(&payload).map_err":
        count = len(re.findall(r"dirents\(&payload\)\s*\.map_err", pfs))
    else:
        count = pfs.count(call)
    if count != 1:
        raise SystemExit(f"PFS dirent caller audit: missing or duplicate call: {call}")
if "is_junk" in pfs:
    raise SystemExit("PFS reader audit: junk-name filtering remains in the Inspector tree")
pfs_path.write_text(pfs)

# PS5 PKG: keep all paths and make directory parsing fail on malformed/truncated records.
pkg_path = Path("vendor/ps5upload-fpkg/src/pkg_source.rs")
pkg = pkg_path.read_text()
pkg = replace_once(
    pkg,
    "use crate::source::{is_junk, SourceFile, SourceTree};",
    "use crate::source::{SourceFile, SourceTree};",
    "PKG source import",
)
pkg = replace_once(
    pkg,
    """        for (f, loc) in paired {
            // Map every afid before filtering: ignored files still occupy space in a flat
            // package. The visible tree follows the folder and image readers' junk rules.
            if f.path.split('/').any(is_junk) {
                continue;
            }
            self.files.push(f);
            self.locations.push(loc);
        }""",
    """        for (f, loc) in paired {
            self.files.push(f);
            self.locations.push(loc);
        }""",
    "PKG visible file filter",
)
# These junk counters and the empty-directory rule are changed together in old_walk below.
pkg = replace_once(
    pkg,
    "let block = match self.region.at(node.offset, node.size.min(MAX_META_BYTES)) {",
    """if node.size > MAX_META_BYTES {
            return Err(bad(format!(
                "{}: directory exceeds the {MAX_META_BYTES} byte inspection limit",
                shown(prefix)
            )));
        }
        let block = match self.region.at(node.offset, node.size) {""",
    "PKG oversized directory guard",
)
pkg = replace_once(
    pkg,
    "if e.size == 0 || self.files.iter().any(|f| f.path == path) {",
    "if self.files.iter().any(|f| f.path == path) {",
    "PKG zero-byte container entries",
)
pkg = replace_once(
    pkg,
    """            if path
                .match_indices('/')
                .any(|(at, _)| self.files.iter().any(|f| f.path == path[..at]))
            {
                continue;
            }""",
    """            if path
                .match_indices('/')
                .any(|(at, _)| self.files.iter().any(|f| f.path == path[..at]))
            {
                self.left_out.push(format!(
                    "{path} was not restored because an existing file occupies one of its parent folders"
                ));
                continue;
            }""",
    "PKG container path conflict",
)

helper_anchor = """struct Walk<'a> {
    region: &'a Region,"""
helper = """fn parse_dirents(block: &[u8], directory: &str) -> Result<Vec<(usize, i32, String)>> {
    let fail = |why: &str| bad(format!("{directory}: {why}"));
    let mut entries = Vec::new();
    let mut offset = 0usize;
    while offset < block.len() {
        let left = block.len() - offset;
        let in_block = 0x10000 - offset % 0x10000;
        let available = left.min(16).min(in_block);
        if block[offset..offset + available].iter().all(|byte| *byte == 0) {
            let block_end = (offset + in_block).min(block.len());
            if block[offset..block_end].iter().any(|byte| *byte != 0) {
                return Err(fail("non-zero data follows directory padding"));
            }
            let next = offset + in_block;
            if !offset.is_multiple_of(0x10000) && next < block.len() {
                offset = next;
                continue;
            }
            break;
        }
        if left < 16 {
            return Err(fail("truncated directory-entry header"));
        }
        let child = le32(block, offset) as usize;
        let kind = crate::i32le(block, offset + 4);
        let name_len = le32(block, offset + 8) as usize;
        let entry_size = le32(block, offset + 12) as usize;
        if entry_size < 17
            || entry_size % 8 != 0
            || entry_size > in_block
            || entry_size > left
            || name_len == 0
            || name_len > entry_size - 16
        {
            return Err(fail("invalid or truncated directory-entry length"));
        }
        let raw_name = &block[offset + 16..offset + 16 + name_len];
        let name = std::str::from_utf8(raw_name)
            .map_err(|_| fail("directory-entry name is not valid UTF-8"))?
            .to_string();
        if name.contains('/') || name.contains('\\0') {
            return Err(fail("directory-entry name contains a slash or NUL"));
        }
        entries.push((child, kind, name));
        offset += entry_size;
    }
    Ok(entries)
}

struct Walk<'a> {
    region: &'a Region,"""
pkg = replace_once(pkg, helper_anchor, helper, "PKG strict directory parser insertion")

old_walk = """        if !block.is_empty() && !budget.blocks.insert(node.offset) {
            return Err(bad(format!(
                "the package's directories share the block at {:#x} (inode {ino})",
                node.offset
            )));
        }
        let mut children = 0usize;
        let mut o = 0usize;
        while block.len() - o >= 16 {
            let child = le32(block, o) as usize;
            let kind = crate::i32le(block, o + 4);
            let name_len = le32(block, o + 8) as usize;
            let ent_size = le32(block, o + 12) as usize;
            // Compared as what is left, never added up: the two lengths are the file's.
            let left = block.len() - o;
            if ent_size == 0 || name_len > left - 16 {
                break;
            }
            budget.listed += 1;
            if budget.listed > MAX_ENTRIES {
                return Err(bad(format!(
                    "the package's directories hold more than {MAX_ENTRIES} entries"
                )));
            }
            let name = String::from_utf8_lossy(&block[o + 16..o + 16 + name_len]).into_owned();
            // An entry that claims to run past the block ends the directory after it.
            o += ent_size.min(left);
            if name == "." || name == ".." {
                continue;
            }
            if name.is_empty() || name.contains('/') || name.contains('\\0') {
                return Err(bad(format!(
                    "the package holds an entry named {name:?}, which no folder can hold"
                )));
            }
            let path = format!("{prefix}{name}");
            budget.path_bytes += path.len();
            if budget.path_bytes > MAX_PATH_BYTES {
                return Err(bad("the package's paths are over 256 MiB"));
            }
            match kind {
                DIRENT_DIR => {
                    children += usize::from(!is_junk(&name));
                    self.dir(child, &format!("{path}/"), depth + 1, budget, files, empty)?;
                }
                DIRENT_FILE => {
                    children += usize::from(!is_junk(&name));
                    let f = match self.inode(child) {
                        Err(e) if self.base_only(&e) => {
                            budget.in_base.push(path);
                            continue;
                        }
                        f => f?,
                    };
                    if f.mode & 0x8000 == 0 {
                        return Err(bad(format!("{path} is listed as a file but is not one")));
                    }
                    files.push(Found {
                        path,
                        size: f.size,
                        logical: f.offset,
                        afid: i64::from(f.afid),
                    });
                }
                other => {
                    return Err(bad(format!(
                        "{path} has entry kind {other}, which this reader does not know"
                    )))
                }
            }
        }
        if children == 0 && !prefix.is_empty() && !prefix.split('/').any(is_junk) {
            empty.push(prefix.trim_end_matches('/').to_string());
        }"""
new_walk = """        if !block.is_empty() && !budget.blocks.insert(node.offset) {
            return Err(bad(format!(
                "the package's directories share the block at {:#x} (inode {ino})",
                node.offset
            )));
        }
        let entries = parse_dirents(block, &shown(prefix))?;
        budget.listed += entries.len();
        if budget.listed > MAX_ENTRIES {
            return Err(bad(format!(
                "the package's directories hold more than {MAX_ENTRIES} entries"
            )));
        }
        let mut children = 0usize;
        for (child, kind, name) in entries {
            if name == "." || name == ".." {
                continue;
            }
            if name.is_empty() {
                return Err(bad(format!(
                    "the package holds an empty entry name in {}",
                    shown(prefix)
                )));
            }
            let path = format!("{prefix}{name}");
            budget.path_bytes += path.len();
            if budget.path_bytes > MAX_PATH_BYTES {
                return Err(bad("the package's paths are over 256 MiB"));
            }
            match kind {
                DIRENT_DIR => {
                    children += 1;
                    self.dir(child, &format!("{path}/"), depth + 1, budget, files, empty)?;
                }
                DIRENT_FILE => {
                    children += 1;
                    let f = match self.inode(child) {
                        Err(e) if self.base_only(&e) => {
                            budget.in_base.push(path);
                            continue;
                        }
                        f => f?,
                    };
                    if f.mode & 0x8000 == 0 {
                        return Err(bad(format!("{path} is listed as a file but is not one")));
                    }
                    files.push(Found {
                        path,
                        size: f.size,
                        logical: f.offset,
                        afid: i64::from(f.afid),
                    });
                }
                other => {
                    return Err(bad(format!(
                        "{path} has entry kind {other}, which this reader does not know"
                    )))
                }
            }
        }
        if children == 0 && !prefix.is_empty() {
            empty.push(prefix.trim_end_matches('/').to_string());
        }"""
pkg = replace_once(pkg, old_walk, new_walk, "PKG strict walk")
pkg = replace_once(
    pkg,
    """        if found.is_empty() && carried.is_none() {
            return Err(bad("the package holds no files"));
        }

""",
    """        // A tree may contain only empty folders or container-backed files.

""",
    "PKG empty directory trees",
)
pkg_path.write_text(pkg)

# Surface reader notes, including protected entries that cannot be decrypted and patch entries
# that are not physically carried by the selected package.
inspect_path = Path("crates/ps5-dump-forge-core/src/inspect.rs")
inspect = inspect_path.read_text()
inspect = replace_once(
    inspect,
    """    let (mut info, mut findings) = match ps4 {
        Some(k) => crate::ps4::input(k, path, tree.as_mut()),
        None => preflight::input(tree.as_mut()),
    };""",
    """    let (mut info, mut findings) = match ps4 {
        Some(k) => crate::ps4::input(k, path, tree.as_mut()),
        None => preflight::input(tree.as_mut()),
    };
    let mut source_notes = tree.notes();""",
    "Inspector source notes capture",
)
inspect = replace_once(
    inspect,
    """    if patch {
        info.additional_content = false;
        findings.clear();
    }
    findings.append(&mut pfs_findings);""",
    """    if patch {
        info.additional_content = false;
        findings.clear();
    }
    findings.append(&mut source_notes);
    findings.append(&mut pfs_findings);""",
    "Inspector source notes display",
)
inspect_path.write_text(inspect)

# Parser-level regression tests: names are retained; truncated, malformed and non-UTF-8
# records are not silently accepted as a shorter tree.
pkg = pkg_path.read_text()
if "mod inspector_dirent_tests" in pkg:
    raise SystemExit("PKG dirent regression tests already exist")
pkg += """

#[cfg(test)]
mod inspector_dirent_tests {
    use super::*;

    fn record(kind: i32, name: &[u8]) -> Vec<u8> {
        let size = (16 + name.len() + 7) & !7;
        let mut bytes = vec![0u8; size];
        bytes[0..4].copy_from_slice(&2u32.to_le_bytes());
        bytes[4..8].copy_from_slice(&(kind as u32).to_le_bytes());
        bytes[8..12].copy_from_slice(&(name.len() as u32).to_le_bytes());
        bytes[12..16].copy_from_slice(&(size as u32).to_le_bytes());
        bytes[16..16 + name.len()].copy_from_slice(name);
        bytes
    }

    #[test]
    fn keeps_metadata_named_pkg_files() {
        let parsed = parse_dirents(&record(DIRENT_FILE, b".DS_Store"), "root").unwrap();
        assert_eq!(parsed.len(), 1);
        assert_eq!(parsed[0].2, ".DS_Store");
    }

    #[test]
    fn refuses_a_truncated_pkg_directory_entry() {
        let mut bytes = record(DIRENT_FILE, b"file.bin");
        bytes.truncate(18);
        assert!(parse_dirents(&bytes, "root").is_err());
    }

    #[test]
    fn refuses_non_utf8_pkg_names() {
        let parsed = record(DIRENT_FILE, &[0xFF, 0xFE]);
        assert!(parse_dirents(&parsed, "root").is_err());
    }

    #[test]
    fn refuses_unaligned_pkg_directory_record_sizes() {
        let mut bytes = record(DIRENT_FILE, b"file.bin");
        bytes[12..16].copy_from_slice(&25u32.to_le_bytes());
        assert!(parse_dirents(&bytes, "root").is_err());
    }

    #[test]
    fn reads_pkg_directory_entries_after_64k_padding() {
        let mut bytes = record(DIRENT_FILE, b"first.bin");
        bytes.resize(0x10000, 0);
        bytes.extend(record(DIRENT_FILE, b"second.bin"));
        let parsed = parse_dirents(&bytes, "root").unwrap();
        assert_eq!(parsed.len(), 2);
        assert_eq!(parsed[1].2, "second.bin");
    }

    #[test]
    fn refuses_nonzero_data_after_a_pkg_directory_terminator() {
        let mut bytes = vec![0u8; 32];
        bytes[20] = 1;
        assert!(parse_dirents(&bytes, "root").is_err());
    }
}
"""
if "is_junk" in pkg:
    raise SystemExit("PKG reader audit: junk-name filtering remains in the Inspector tree")
if "parse_dirents(block, &shown(prefix))?" not in pkg:
    raise SystemExit("PKG reader audit: strict directory parser is not connected to the tree walk")
pkg_path.write_text(pkg)


# PS4 PKG: strict root-directory parsing and visible warnings for unmapped container entries.
ps4_path = Path("vendor/ps5upload-fpkg/src/ps4_pkg.rs")
ps4 = ps4_path.read_text()
ps4 = replace_once(
    ps4,
    "const PFSC_MAGIC: u32 = 0x4353_4650;",
    """const PFSC_MAGIC: u32 = 0x4353_4650;
const DIRENT_FILE: i32 = 2;
const DIRENT_DIR: i32 = 3;
const DIRENT_DOT: i32 = 4;
const DIRENT_DOTDOT: i32 = 5;""",
    "PS4 directory entry constants",
)
old_sce = """fn sce_sys_entries(c: &Cnt, passcode: &str) -> Vec<(String, Vec<u8>)> {
    let names = c.entry(NAMES_ID).map(|e| c.payload(e).to_vec());
    let table = be32(&c.bytes, 0x18) as usize;
    let mut out = Vec::new();
    for (i, e) in c.entries.iter().enumerate() {
        // Digests, keys, metadata and the names table are the container's own.
        if e.id < 0x400 || e.id == 0x40A {
            continue;
        }
        let named = names.as_ref().and_then(|blob| {
            let rest = blob.get(e.name_off as usize..)?;
            let end = rest.iter().position(|b| *b == 0)?;
            std::str::from_utf8(&rest[..end]).ok().map(str::to_string)
        });
        let Some(name) = named
            .filter(|n| !n.is_empty())
            .or_else(|| system_name(e.id).map(str::to_string))
        else {
            continue;
        };
        if name.contains("..") || name.starts_with('/') {
            continue;
        }
        let row = &c.bytes[table + i * 32..table + i * 32 + 32];
        out.push((format!("sce_sys/{name}"), entry_bytes(c, e, row, passcode)));
    }
    out
}"""
new_sce = """fn sce_sys_entries(c: &Cnt, passcode: &str) -> (Vec<(String, Vec<u8>)>, Vec<String>) {
    let names = c.entry(NAMES_ID).map(|e| c.payload(e).to_vec());
    let table = be32(&c.bytes, 0x18) as usize;
    let mut out = Vec::new();
    let mut notes = Vec::new();
    for (i, e) in c.entries.iter().enumerate() {
        // Digests, keys, metadata and the names table are the container's own.
        if e.id < 0x400 || e.id == 0x40A {
            continue;
        }
        let named = names.as_ref().and_then(|blob| {
            let rest = blob.get(e.name_off as usize..)?;
            let end = rest.iter().position(|b| *b == 0)?;
            std::str::from_utf8(&rest[..end]).ok().map(str::to_string)
        });
        let Some(name) = named
            .filter(|n| !n.is_empty())
            .or_else(|| system_name(e.id).map(str::to_string))
        else {
            notes.push(format!(
                "PS4 container entry {:#x} has no supported filename and was not listed",
                e.id
            ));
            continue;
        };
        if name.starts_with('/')
            || name.contains('\\\\')
            || name.contains('\\0')
            || name.split('/').any(|part| part.is_empty() || part == "." || part == "..")
        {
            notes.push(format!(
                "PS4 container entry {:#x} has an unsafe path {name:?} and was not listed",
                e.id
            ));
            continue;
        }
        let row = &c.bytes[table + i * 32..table + i * 32 + 32];
        out.push((format!("sce_sys/{name}"), entry_bytes(c, e, row, passcode)));
    }
    (out, notes)
}"""
ps4 = replace_once(ps4, old_sce, new_sce, "PS4 sce_sys entry mapping")

ps4 = replace_once(
    ps4,
    """pub struct Ps4Package {
    info: Ps4Info,
    inner: PfsSource,
    extras: Vec<(String, Vec<u8>)>,
    files: Vec<SourceFile>,
    /// The inner image's empty folders, less those the container's files went into.
    empty_dirs: Vec<String>,
}""",
    """pub struct Ps4Package {
    info: Ps4Info,
    inner: PfsSource,
    extras: Vec<(String, Vec<u8>)>,
    files: Vec<SourceFile>,
    /// The inner image's empty folders, less those the container's files went into.
    empty_dirs: Vec<String>,
    /// Container entries that could not safely be mapped into the visible tree.
    notes: Vec<String>,
}""",
    "PS4 package notes field",
)

root_helper_anchor = """/// What a PS4 package is: see the module docs.
#[derive(Debug, Clone, Copy, PartialEq, Eq, serde::Serialize)]"""
root_helper = """/// Finds the pfs_image.dat inode in the PS4 package's root directory.
/// Zero padding may move the next record to the following 64 KiB directory block.
fn find_pfs_image_inode(dir: &[u8]) -> Result<u32> {
    let mut pos = 0usize;
    let mut found = None;
    while pos < dir.len() {
        let left = dir.len() - pos;
        let in_block = 0x10000 - pos % 0x10000;
        let available = left.min(16).min(in_block);
        if available == 0 {
            break;
        }
        if dir[pos..pos + available].iter().all(|byte| *byte == 0) {
            let block_end = (pos + in_block).min(dir.len());
            if dir[pos..block_end].iter().any(|byte| *byte != 0) {
                return format_err("the PS4 package's root directory has data after padding");
            }
            let next = pos + in_block;
            if !pos.is_multiple_of(0x10000) && next < dir.len() {
                pos = next;
                continue;
            }
            break;
        }
        if left < 16 {
            return format_err("the PS4 package's root directory has a truncated entry header");
        }
        let ino = le32(dir, pos);
        let kind = crate::i32le(dir, pos + 4);
        let name_len = le32(dir, pos + 8) as usize;
        let entry_size = le32(dir, pos + 12) as usize;
        if entry_size < 17
            || entry_size % 8 != 0
            || entry_size > left
            || entry_size > in_block
            || name_len == 0
            || name_len > entry_size - 16
        {
            return format_err("the PS4 package's root directory has an invalid or truncated entry");
        }
        let name = &dir[pos + 16..pos + 16 + name_len];
        if name.contains(&0) || name.contains(&b'/') || std::str::from_utf8(name).is_err() {
            return format_err("the PS4 package's root directory has an invalid entry name");
        }
        if kind != DIRENT_FILE
            && kind != DIRENT_DIR
            && kind != DIRENT_DOT
            && kind != DIRENT_DOTDOT
        {
            return format_err(format!(
                "the PS4 package's root directory has unsupported entry type {kind}"
            ));
        }
        if name == b"pfs_image.dat" {
            if kind != DIRENT_FILE {
                return format_err("pfs_image.dat is listed as a directory, not a file");
            }
            if found.replace(ino).is_some() {
                return format_err("the PS4 package's root directory lists pfs_image.dat twice");
            }
        }
        pos += entry_size;
    }
    found.ok_or_else(|| Error::Format("the PS4 package's image has no pfs_image.dat".to_string()))
}

/// What a PS4 package is: see the module docs.
#[derive(Debug, Clone, Copy, PartialEq, Eq, serde::Serialize)]"""
ps4 = replace_once(ps4, root_helper_anchor, root_helper, "PS4 root directory parser insertion")

old_root = """        let dir_len = (le64(uroot, 8) as usize).min(dir.len());
        let mut image = None;
        let mut pos = 0;
        while pos + 16 <= dir_len {
            let ino = le32(&dir, pos) as usize;
            let name_len = le32(&dir, pos + 8) as usize;
            let entry = le32(&dir, pos + 12) as usize;
            if entry < 16 || entry > dir_len - pos || name_len > entry - 16 {
                break;
            }
            if &dir[pos + 16..pos + 16 + name_len] == b"pfs_image.dat" {
                image = inode(ino);
            }
            pos += entry;
        }
        let image = image.ok_or_else(|| {
            Error::Format("the PS4 package's image has no pfs_image.dat".to_string())
        })?;"""
new_root = """        let dir_len = usize::try_from(le64(uroot, 8))
            .map_err(|_| Error::Format("the PS4 package's root directory is too large to address".into()))?;
        if dir.len() < dir_len {
            return format_err("the PS4 package's root directory ended before its declared size");
        }
        let image_ino = find_pfs_image_inode(&dir[..dir_len])?;
        let image = inode(image_ino as usize)
            .ok_or_else(|| Error::Format(format!("pfs_image.dat points outside the PS4 inode table (inode {image_ino})")))?;"""
ps4 = replace_once(ps4, old_root, new_root, "PS4 root directory walk")

old_entries = """        let entries = if info.kind == Ps4Kind::Addon {
            Vec::new()
        } else {
            sce_sys_entries(&c, passcode)
        };
        for (path, bytes) in entries {
            if files.iter().any(|f| f.path.eq_ignore_ascii_case(&path)) {
                continue;
            }
            files.push(SourceFile {
                path: path.clone(),
                size: bytes.len() as u64,
            });
            extras.push((path, bytes));
        }"""
new_entries = """        let (entries, mut notes) = if info.kind == Ps4Kind::Addon {
            (Vec::new(), Vec::new())
        } else {
            sce_sys_entries(&c, passcode)
        };
        for (path, bytes) in entries {
            if files.iter().any(|f| f.path.eq_ignore_ascii_case(&path)) {
                notes.push(format!(
                    "{path} was not added from the PS4 container because the image already contains that path"
                ));
                continue;
            }
            files.push(SourceFile {
                path: path.clone(),
                size: bytes.len() as u64,
            });
            extras.push((path, bytes));
        }
        notes.sort();"""
ps4 = replace_once(ps4, old_entries, new_entries, "PS4 container extras and notes")

ps4 = replace_once(
    ps4,
    """            extras,
            files,
            empty_dirs,
        })""",
    """            extras,
            files,
            empty_dirs,
            notes,
        })""",
    "PS4 notes initialization",
)

ps4 = replace_once(
    ps4,
    """            !files.iter().any(|f| {
                f.path.len() > dir.len()
                    && f.path.as_bytes()[dir.len()] == b'/'
                    && f.path[..dir.len()].eq_ignore_ascii_case(dir)
            })""",
    """            !files.iter().any(|f| {
                f.path.as_bytes().get(dir.len()) == Some(&b'/')
                    && f.path.get(..dir.len()).is_some_and(|prefix| prefix.eq_ignore_ascii_case(dir))
            })""",
    "PS4 empty directory UTF-8 boundary",
)
ps4 = replace_once(
    ps4,
    """    fn describe(&self) -> String {
        let what = match self.info.kind {
            Ps4Kind::Game => "PS4 package",
            Ps4Kind::Patch => "PS4 update package",
            Ps4Kind::Addon => "PS4 add-on package",
        };
        format!("{what}: {}", self.inner.describe())
    }
}""",
    """    fn describe(&self) -> String {
        let what = match self.info.kind {
            Ps4Kind::Game => "PS4 package",
            Ps4Kind::Patch => "PS4 update package",
            Ps4Kind::Addon => "PS4 add-on package",
        };
        format!("{what}: {}", self.inner.describe())
    }
    fn notes(&self) -> Vec<String> {
        self.notes.clone()
    }
}""",
    "PS4 source notes",
)

ps4 += """

#[cfg(test)]
mod inspector_root_dir_tests {
    use super::*;

    fn record(inode: u32, kind: i32, name: &[u8]) -> Vec<u8> {
        let size = (16 + name.len() + 7) & !7;
        let mut bytes = vec![0u8; size];
        bytes[0..4].copy_from_slice(&inode.to_le_bytes());
        bytes[4..8].copy_from_slice(&(kind as u32).to_le_bytes());
        bytes[8..12].copy_from_slice(&(name.len() as u32).to_le_bytes());
        bytes[12..16].copy_from_slice(&(size as u32).to_le_bytes());
        bytes[16..16 + name.len()].copy_from_slice(name);
        bytes
    }

    #[test]
    fn accepts_standard_dot_and_dotdot_directory_entries() {
        let mut bytes = record(1, DIRENT_DOT, b".");
        bytes.extend(record(0, DIRENT_DOTDOT, b".."));
        bytes.extend(record(7, DIRENT_FILE, b"pfs_image.dat"));
        assert_eq!(find_pfs_image_inode(&bytes).unwrap(), 7);
    }

    #[test]
    fn finds_pfs_image_after_directory_block_padding() {
        let mut bytes = record(3, DIRENT_FILE, b"other.dat");
        bytes.resize(0x10000, 0);
        bytes.extend(record(7, DIRENT_FILE, b"pfs_image.dat"));
        assert_eq!(find_pfs_image_inode(&bytes).unwrap(), 7);
    }

    #[test]
    fn rejects_a_truncated_root_directory_entry() {
        let mut bytes = record(7, DIRENT_FILE, b"pfs_image.dat");
        bytes.truncate(18);
        assert!(find_pfs_image_inode(&bytes).is_err());
    }

    #[test]
    fn rejects_an_unknown_root_directory_entry_type() {
        let bytes = record(7, 99, b"unknown");
        assert!(find_pfs_image_inode(&bytes).is_err());
    }

    #[test]
    fn rejects_an_unaligned_root_directory_record_size() {
        let mut bytes = record(7, DIRENT_FILE, b"pfs_image.dat");
        bytes[12..16].copy_from_slice(&31u32.to_le_bytes());
        assert!(find_pfs_image_inode(&bytes).is_err());
    }
}
"""
if "fn sce_sys_entries(c: &Cnt, passcode: &str) -> Vec<(String, Vec<u8>)>" in ps4:
    raise SystemExit("PS4 reader audit: legacy container-entry return type remains")
if ps4.count("sce_sys_entries(&c, passcode)") != 1:
    raise SystemExit("PS4 reader audit: container entry mapping call is missing or ambiguous")
if ps4.count("fn notes(&self) -> Vec<String>") != 1:
    raise SystemExit("PS4 reader audit: unmapped container notes are not exposed")
ps4_path.write_text(ps4)

# Keep the converter's existing junk policy, but let the Inspector read the original tree.
convert_path = Path("crates/ps5-dump-forge-core/src/convert.rs")
convert = convert_path.read_text()
convert = replace_once(
    convert,
    """pub(crate) fn open_source(
    path: &Path,
    kind: Kind,
    cancel: &AtomicBool,
) -> anyhow::Result<Box<dyn SourceTree>> {""",
    """pub(crate) fn open_source(
    path: &Path,
    kind: Kind,
    cancel: &AtomicBool,
) -> anyhow::Result<Box<dyn SourceTree>> {
    Ok(Box::new(JunkFiltered::new(open_source_unfiltered(path, kind, cancel)?)))
}

pub(crate) fn open_source_unfiltered(
    path: &Path,
    kind: Kind,
    cancel: &AtomicBool,
) -> anyhow::Result<Box<dyn SourceTree>> {""",
    "Convert source-open split",
)
convert = replace_once(
    convert,
    """        let tree = crate::remote::open(path, kind, cancel)?;
        return Ok(Box::new(JunkFiltered::new(tree)));""",
    """        return crate::remote::open(path, kind, cancel);""",
    "Convert SAF remote filter boundary",
)
convert = replace_once(
    convert,
    """        let tree = crate::net::open(path, kind, cancel)?;
        return Ok(Box::new(JunkFiltered::new(tree)));""",
    """        return crate::net::open(path, kind, cancel);""",
    "Convert network filter boundary",
)
convert = replace_once(
    convert,
    "Ok(Box::new(JunkFiltered::new(image)))",
    "Ok(image)",
    "Convert local filter boundary",
)
if "pub(crate) fn open_source_unfiltered(" not in convert:
    raise SystemExit("Converter audit: unfiltered source implementation is missing")
if "Ok(Box::new(JunkFiltered::new(image)))" in convert:
    raise SystemExit("Converter audit: local junk filtering was not preserved at the conversion boundary")
convert_path.write_text(convert)

# Inspector paths use the unfiltered reader. Conversion still calls open_source().
inspect_path = Path("crates/ps5-dump-forge-core/src/inspect.rs")
inspect = inspect_path.read_text()
for old, new, label, expected in [
    (
        "use crate::convert::{Kind, Nested, open_source, percent};",
        "use crate::convert::{Kind, Nested, open_source_unfiltered, percent};",
        "Inspector import",
        1,
    ),
    (
        "open_source(path, kind, &AtomicBool::new(false))?",
        "open_source_unfiltered(path, kind, &AtomicBool::new(false))?",
        "Inspector raw-open calls",
        2,
    ),
    (
        "Box::new(JunkFiltered::new(Box::new(pkg)))",
        "Box::new(pkg)",
        "Inspector PKG wrappers",
        2,
    ),
    (
        "Box::new(JunkFiltered::new(Box::new(pfs)))",
        "Box::new(pfs)",
        "Inspector PFS wrapper",
        1,
    ),
    (
        "Box::new(JunkFiltered::new(tree))",
        "Box::new(tree)",
        "Inspector FFPSC wrapper",
        1,
    ),
]:
    if inspect.count(old) != expected:
        raise SystemExit(f"{label}: expected {expected} anchors, found {inspect.count(old)}")
    inspect = inspect.replace(old, new)
if inspect.count("open_source_unfiltered(path, kind, &AtomicBool::new(false))?") != 2:
    raise SystemExit("Inspector reader audit: not all package opens use the unfiltered source")
if "open_source(path, kind, &AtomicBool::new(false))?" in inspect:
    raise SystemExit("Inspector reader audit: a filtered package open remains")
if "Box::new(JunkFiltered::new(tree))" in inspect:
    raise SystemExit("Inspector reader audit: the FFPSC source is still junk-filtered")
inspect_path.write_text(inspect)

print("Reader audit patch applied: PFS records are strict, active names are retained, and Inspector reads unfiltered trees while conversion filtering remains unchanged.")


# PFS: map every logical byte through direct, contiguous-run and five-level indirect pointers.
# The old contiguous-run assumption silently misread fragmented files; this maps their
# physical blocks in logical order and uses the same mapping for directories and PFSC streams.
pfs_path = Path("vendor/ps5upload-fpkg/src/pfs_source.rs")
pfs = pfs_path.read_text()

pfs = replace_once(
    pfs,
    """struct Entry {
    base: u64,
    stored: u64,""",
    """struct Entry {
    blocks: Vec<u64>,
    stored: u64,""",
    "PFS mapped entry storage",
)
pfs = replace_once(
    pfs,
    """    image_len: u64,
    block_size: u64,
    files: Vec<SourceFile>,""",
    """    image_len: u64,
    block_size: u64,
    data_start_block: u64,
    files: Vec<SourceFile>,""",
    "PFS data-area boundary",
)
pfs = replace_once(
    pfs,
    """            image_len,
            block_size,
            files: Vec::new(),""",
    """            image_len,
            block_size,
            data_start_block: inode_blocks + 2,
            files: Vec::new(),""",
    "PFS data-area initialization",
)

map_methods = """    /// Expands the inode's twelve direct pointers and five single-indirect pointer blocks.
    /// PFS block numbers are absolute image block numbers; 0 and -1 mark unused slots.
    fn inode_blocks(&mut self, inode: &Inode, byte_len: u64) -> Result<Vec<u64>> {
        let needed = usize::try_from(byte_len.div_ceil(self.block_size))
            .map_err(|_| self.bad("the PFS file needs too many data blocks"))?;
        if needed == 0 {
            return Ok(Vec::new());
        }
        let total_blocks = self.image_len / self.block_size;
        let mut result = Vec::with_capacity(needed);
        for &pointer in &inode.direct {
            if result.len() == needed { break; }
            let block = u64::from(pointer);
            if block == 0 || block == u64::from(u32::MAX)
                || block < self.data_start_block || block >= total_blocks
            {
                return Err(self.bad("an inode contains an invalid PFS data-block pointer"));
            }
            if result.contains(&block) {
                return Err(self.bad("an inode maps the same PFS data block more than once"));
            }
            result.push(block);
        }
        for &indirect_block in &inode.indirect {
            if result.len() == needed { break; }
            let indirect_block = u64::from(indirect_block);
            if indirect_block == 0 || indirect_block == u64::from(u32::MAX) {
                return Err(self.bad("the PFS inode is missing an indirect block pointer"));
            }
            if indirect_block < self.data_start_block || indirect_block >= total_blocks {
                return Err(self.bad("the PFS inode's indirect block pointer is outside the data area"));
            }
            let pointer_bytes = self.bytes(indirect_block * self.block_size, self.block_size)?;
            for pointer in pointer_bytes.chunks_exact(4) {
                if result.len() == needed { break; }
                let block = u32::from_le_bytes(pointer.try_into().unwrap());
                if block == 0 || block == u32::MAX {
                    return Err(self.bad("the PFS indirect block ends before the file's declared size"));
                }
                let block = u64::from(block);
                if block < self.data_start_block || block >= total_blocks {
                    return Err(self.bad("an indirect pointer references a block outside the PFS data area"));
                }
                if result.contains(&block) {
                    return Err(self.bad("an inode maps the same PFS data block more than once"));
                }
                result.push(block);
            }
        }
        if result.len() != needed {
            return Err(self.bad("the PFS inode's direct and indirect pointers do not cover its declared size"));
        }
        Ok(result)
    }

    /// Reads a logical byte range from a possibly fragmented PFS block map.
    fn read_mapped_range(&mut self, blocks: &[u64], offset: u64, len: u64) -> Result<Vec<u8>> {
        let end = offset.checked_add(len)
            .ok_or_else(|| self.bad("a PFS logical read range overflows"))?;
        let capacity = (blocks.len() as u64).checked_mul(self.block_size)
            .ok_or_else(|| self.bad("the PFS block map is too large"))?;
        if end > capacity {
            return Err(self.bad("the PFS block map is shorter than the requested data"));
        }
        let len_usize = usize::try_from(len)
            .map_err(|_| self.bad("the PFS read range is too large for this device"))?;
        let mut out = Vec::with_capacity(len_usize);
        let mut cursor = offset;
        while cursor < end {
            let logical_index = usize::try_from(cursor / self.block_size)
                .map_err(|_| self.bad("the PFS logical block index is too large"))?;
            let within = cursor % self.block_size;
            let take = (end - cursor).min(self.block_size - within);
            let physical = *blocks.get(logical_index)
                .ok_or_else(|| self.bad("the PFS block map is incomplete"))?;
            let physical_offset = physical.checked_mul(self.block_size)
                .and_then(|base| base.checked_add(within))
                .ok_or_else(|| self.bad("a PFS physical block offset overflows"))?;
            out.extend_from_slice(&self.bytes(physical_offset, take)?);
            cursor += take;
        }
        Ok(out)
    }

    fn walk(
        &mut self,
        inodes: &[Inode],"""
pfs = replace_once(
    pfs,
    """    fn walk(
        &mut self,
        inodes: &[Inode],""",
    map_methods,
    "PFS block-map reader insertion",
)

pfs = replace_once(
    pfs,
    """        if !inode.contiguous() {
            return Err(self.bad(&format!(
                "directory {prefix}: fragmented PFS directory blocks are not supported by this reader"
            )));
        }
""",
    "",
    "PFS fragmented directory refusal removal",
)
pfs = replace_once(
    pfs,
    """        let payload = self.bytes(u64::from(inode.first_block) * self.block_size, inode.size)?;""",
    """        let directory_blocks = self.inode_blocks(&inode, inode.size)?;
        let payload = self.read_mapped_range(&directory_blocks, 0, inode.size)?;""",
    "PFS directory block-map connection",
)
pfs = replace_once(
    pfs,
    """                    if !child.contiguous() {
                        return Err(self.bad(&format!(
                            "{path}: fragmented PFS file blocks are not supported by this reader yet"
                        )));
                    }
""",
    "",
    "PFS fragmented file refusal removal",
)
pfs = replace_once(
    pfs,
    """                let base = u64::from(child.first_block) * self.block_size;
                if child.stored() > 0
                    && base
                        .checked_add(child.stored())
                        .is_none_or(|end| end > self.image_len)
                {
                    return Err(self.bad(&format!("{path}: the PFS image is shorter than what it holds")));
                }
                out.push((
                    SourceFile {
                        path,
                        size: child.logical(),
                    },
                    Entry {
                        base: u64::from(child.first_block) * self.block_size,
                        stored: child.stored(),""",
    """                let stored = child.stored();
                let file_blocks = self.inode_blocks(child, stored)?;
                out.push((
                    SourceFile {
                        path,
                        size: child.logical(),
                    },
                    Entry {
                        blocks: file_blocks,
                        stored,""",
    "PFS file block-map connection",
)

pfs = replace_once(
    pfs,
    """        let (base, stored, size) = {
            let e = &self.entries[i];
            (e.base, e.stored, e.size)
        };
        let head = self.bytes(base, PFSC_HEADER_LEN as u64)?;""",
    """        let (file_blocks, stored, size) = {
            let e = &self.entries[i];
            (e.blocks.clone(), e.stored, e.size)
        };
        let head = self.read_mapped_range(&file_blocks, 0, PFSC_HEADER_LEN as u64)?;""",
    "PFS fragmented PFSC header",
)
pfs = replace_once(
    pfs,
    """        let table = self.bytes(
            base.checked_add(le64(&head, 0x18))
                .ok_or_else(|| self.bad("a compressed file's block table is out of range"))?,
            table_len(blocks)
                .ok_or_else(|| self.bad("a compressed file's block table is out of range"))?,
        )?;""",
    """        let table = self.read_mapped_range(
            &file_blocks,
            le64(&head, 0x18),
            table_len(blocks)
                .ok_or_else(|| self.bad("a compressed file's block table is out of range"))?,
        )?;""",
    "PFS fragmented PFSC offset table",
)
pfs = replace_once(
    pfs,
    """        let (base, size, compressed) = {
            let e = &self.entries[i];
            (e.base, e.size, e.compressed)
        };""",
    """        let (mapped_blocks, size, compressed) = {
            let e = &self.entries[i];
            (e.blocks.clone(), e.size, e.compressed)
        };""",
    "PFS mapped range metadata",
)
pfs = replace_once(
    pfs,
    """        if !compressed {
            return self.bytes(base + start, end - start);
        }""",
    """        if !compressed {
            return self.read_mapped_range(&mapped_blocks, start, end - start);
        }""",
    "PFS fragmented uncompressed file read",
)
pfs = replace_once(
    pfs,
    """                let stored = self.bytes(base + from, to - from)?;""",
    """                let stored = self.read_mapped_range(&mapped_blocks, from, to - from)?;""",
    "PFS fragmented compressed sector read",
)
if "fragmented PFS file blocks are not supported" in pfs or "fragmented PFS directory blocks are not supported" in pfs:
    raise SystemExit("PFS map audit: legacy fragmented-layout refusal remains")
if pfs.count("read_mapped_range(") < 6:
    raise SystemExit("PFS map audit: not all directory/file/PFSC read paths use block mapping")
if "data_start_block: inode_blocks + 2" not in pfs:
    raise SystemExit("PFS map audit: PFS data-area boundary was not initialized")
pfs_path.write_text(pfs)


# PFS inode maps follow the console's five-level UFS-style layout.
# 0xFFFFFFFF is NOT an unused slot: it means the remaining blocks continue
# sequentially from the previous physical block. ib[0..4] are levels 1..5.
pfs_path = Path("vendor/ps5upload-fpkg/src/pfs_source.rs")
pfs = pfs_path.read_text()

pfs = replace_once(
    pfs,
    """    flags: u32,
    size: u64,
    size_compressed: u64,
    first_block: u32,""",
    """    flags: u32,
    size: u64,
    size_compressed: u64,
    blocks: u32,
    first_block: u32,""",
    "PFS inode allocated block count",
)
pfs = replace_once(
    pfs,
    """                    size_compressed: le64(n, 0x10),
                    first_block: direct[0],""",
    """                    size_compressed: le64(n, 0x10),
                    blocks: le32(n, 0x60),
                    first_block: direct[0],""",
    "PFS inode block-count parsing",
)

# Existing synthetic Inode literals need the newly parsed count field.
pfs = re.sub(
    r"(Inode \{\n\s+mode: (?:0|INODE_DIR|INODE_FILE),\n\s+flags: 0,\n)",
    lambda m: m.group(1) + re.match(r"\s*", m.group(1).splitlines()[-1]).group(0) + "blocks: 0,\n",
    pfs,
)
pfs = replace_once(
    pfs,
    """            size: 3 * BS as u64,
            size_compressed: 3 * BS as u64,""",
    """            size: 3 * BS as u64,
            size_compressed: 3 * BS as u64,""",
    "PFS direct-map fixture block count",
)

# Test image builder writes the actual inode.blocks field just like a real image.
pfs = replace_once(
    pfs,
    """            img[o + 0x10..o + 0x18].copy_from_slice(&size.to_le_bytes());
            img[o + 0x64..o + 0x68].copy_from_slice(&first.to_le_bytes());""",
    """            img[o + 0x10..o + 0x18].copy_from_slice(&size.to_le_bytes());
            img[o + 0x60..o + 0x64].copy_from_slice(&((*size).div_ceil(BS as u64) as u32).to_le_bytes());
            img[o + 0x64..o + 0x68].copy_from_slice(&first.to_le_bytes());""",
    "PFS test image inode block count",
)

# Replace the preliminary single-indirect implementation with the verified UFS-style
# recursive five-level pointer walk and the -1 contiguous-run marker.
start = pfs.index("    /// Expands the inode's twelve direct pointers")
end = pfs.index("    /// Reads a logical byte range", start)
new_mapper = """    /// Expands the twelve direct pointers and five levels of indirect pointers.
    /// A -1 pointer means the remaining blocks continue sequentially from the previous block.
    fn inode_blocks(&mut self, inode: &Inode, byte_len: u64) -> Result<Vec<u64>> {
        let needed = usize::try_from(byte_len.div_ceil(self.block_size))
            .map_err(|_| self.bad("the PFS file needs too many data blocks"))?;
        if needed == 0 {
            return Ok(Vec::new());
        }
        let total_blocks = self.image_len / self.block_size;
        if needed as u64 > total_blocks.saturating_sub(self.data_start_block) {
            return Err(self.bad("the PFS file claims more data blocks than the image can contain"));
        }
        let allocated = inode.blocks as usize;
        if allocated != 0 && allocated < needed {
            return Err(self.bad("the PFS inode block count is smaller than its declared size"));
        }
        let mut result = Vec::with_capacity(needed);
        let mut seen = std::collections::HashSet::with_capacity(needed);
        let mut last_block: Option<u64> = None;
        let mut visited = std::collections::HashSet::new();

        for (index, &pointer) in inode.direct.iter().enumerate() {
            if result.len() == needed { break; }
            if pointer == u32::MAX {
                if inode.direct[index + 1..].iter().any(|&later| later != 0 && later != u32::MAX)
                    || inode.indirect.iter().any(|&later| later != 0 && later != u32::MAX)
                {
                    return Err(self.bad("the PFS inode has a data pointer after its contiguous-run marker"));
                }
                let mut next = last_block.ok_or_else(|| self.bad("a PFS contiguous-run marker has no preceding block"))?;
                while result.len() < needed {
                    next = next.checked_add(1).ok_or_else(|| self.bad("a PFS contiguous run overflows"))?;
                    self.push_data_block(next, total_blocks, &mut result, &mut seen)?;
                    last_block = Some(next);
                }
                break;
            }
            if pointer == 0 {
                if inode.direct[index + 1..].iter().any(|&later| later != 0) {
                    return Err(self.bad("the PFS inode has a direct data pointer after an empty slot"));
                }
                break;
            }
            let block = u64::from(pointer);
            self.push_data_block(block, total_blocks, &mut result, &mut seen)?;
            last_block = Some(block);
        }

        if result.len() < needed && result.len() < inode.direct.len()
            && inode.indirect.iter().any(|&pointer| pointer != 0)
        {
            return Err(self.bad("the PFS inode begins indirect data before all direct pointers are filled"));
        }

        for (index, &pointer) in inode.indirect.iter().enumerate() {
            if result.len() == needed { break; }
            if pointer == 0 {
                if inode.indirect[index + 1..].iter().any(|&later| later != 0) {
                    return Err(self.bad("the PFS inode has an indirect root after an empty level"));
                }
                break;
            }
            if pointer == u32::MAX {
                if inode.indirect[index + 1..].iter().any(|&later| later != 0 && later != u32::MAX) {
                    return Err(self.bad("the PFS inode has an indirect root after its contiguous-run marker"));
                }
                let mut next = last_block.ok_or_else(|| self.bad("an indirect contiguous-run marker has no preceding data block"))?;
                while result.len() < needed {
                    next = next.checked_add(1).ok_or_else(|| self.bad("an indirect contiguous run overflows"))?;
                    self.push_data_block(next, total_blocks, &mut result, &mut seen)?;
                    last_block = Some(next);
                }
                break;
            }
            let root = u64::from(pointer);
            if root < self.data_start_block || root >= total_blocks {
                return Err(self.bad("a PFS indirect-root pointer is outside the data area"));
            }
            self.collect_indirect(
                root,
                index + 1,
                needed,
                total_blocks,
                &mut result,
                &mut seen,
                &mut visited,
                &mut last_block,
            )?;
        }
        if result.len() != needed {
            return Err(self.bad("the PFS inode's direct and indirect pointers do not cover its declared size"));
        }
        let allocated_with_indirect = needed.saturating_add(visited.len());
        if allocated != 0 && allocated != needed && allocated != allocated_with_indirect {
            return Err(self.bad("the PFS inode's allocated-block count disagrees with its data and indirect maps"));
        }
        if result.iter().any(|block| visited.contains(block)) {
            return Err(self.bad("a PFS data block is also used as an indirect pointer block"));
        }
        Ok(result)
    }

    fn push_data_block(
        &self,
        block: u64,
        total_blocks: u64,
        result: &mut Vec<u64>,
        seen: &mut std::collections::HashSet<u64>,
    ) -> Result<()> {
        if block == 0 || block < self.data_start_block || block >= total_blocks {
            return Err(self.bad("an inode contains an invalid PFS data-block pointer"));
        }
        if !seen.insert(block) {
            return Err(self.bad("an inode maps the same PFS data block more than once"));
        }
        result.push(block);
        Ok(())
    }

    fn collect_indirect(
        &mut self,
        indirect_block: u64,
        depth: usize,
        needed: usize,
        total_blocks: u64,
        result: &mut Vec<u64>,
        seen: &mut std::collections::HashSet<u64>,
        visited: &mut std::collections::HashSet<u64>,
        last_block: &mut Option<u64>,
    ) -> Result<()> {
        if depth == 0 || result.len() >= needed { return Ok(()); }
        if indirect_block < self.data_start_block || indirect_block >= total_blocks {
            return Err(self.bad("a PFS indirect block is outside the data area"));
        }
        if !visited.insert(indirect_block) {
            return Err(self.bad("the PFS indirect-block graph contains a cycle"));
        }
        let bytes = self.bytes(indirect_block * self.block_size, self.block_size)?;
        let pointer_count = bytes.len() / 4;
        for (index, pointer_bytes) in bytes.chunks_exact(4).enumerate() {
            if result.len() >= needed { break; }
            let pointer = u32::from_le_bytes(pointer_bytes.try_into().unwrap());
            if pointer == 0 {
                if bytes[index * 4 + 4..].chunks_exact(4).any(|later| {
                    u32::from_le_bytes(later.try_into().unwrap()) != 0
                }) {
                    return Err(self.bad("an indirect PFS block has a data pointer after an empty slot"));
                }
                break;
            }
            if pointer == u32::MAX {
                if bytes[index * 4 + 4..].chunks_exact(4).any(|later| {
                    let value = u32::from_le_bytes(later.try_into().unwrap());
                    value != 0 && value != u32::MAX
                }) {
                    return Err(self.bad("an indirect PFS block has a data pointer after its contiguous-run marker"));
                }
                let mut next = last_block.ok_or_else(|| self.bad("an indirect contiguous-run marker has no preceding data block"))?;
                for _ in index + 1..pointer_count {
                    if result.len() >= needed { break; }
                    next = next.checked_add(1).ok_or_else(|| self.bad("an indirect contiguous run overflows"))?;
                    self.push_data_block(next, total_blocks, result, seen)?;
                    *last_block = Some(next);
                }
                break;
            }
            let block = u64::from(pointer);
            if depth == 1 {
                self.push_data_block(block, total_blocks, result, seen)?;
                *last_block = Some(block);
            } else {
                self.collect_indirect(
                    block,
                    depth - 1,
                    needed,
                    total_blocks,
                    result,
                    seen,
                    visited,
                    last_block,
                )?;
            }
        }
        Ok(())
    }

"""
pfs = pfs[:start] + new_mapper + pfs[end:]

# Keep the directory duplicate-block guard across every mapped block, not just db[0].
pfs = replace_once(
    pfs,
    """        if inode.size > 0 && !budget.blocks.insert(inode.first_block) {
            return Err(self.bad("two directories in the PFS image share one block"));
        }
        budget.dir_bytes += inode.size;""",
    """        budget.dir_bytes += inode.size;""",
    "PFS old first-block-only directory guard",
)
pfs = replace_once(
    pfs,
    """        let directory_blocks = self.inode_blocks(&inode, inode.size)?;
        let payload = self.read_mapped_range(&directory_blocks, 0, inode.size)?;""",
    """        let directory_blocks = self.inode_blocks(&inode, inode.size)?;
        for block in &directory_blocks {
            if !budget.blocks.insert(*block as u32) {
                return Err(self.bad("two PFS directories share a physical data block"));
            }
        }
        let payload = self.read_mapped_range(&directory_blocks, 0, inode.size)?;""",
    "PFS full directory block-map duplicate guard",
)

# Directory names have namelen bytes followed by a required NUL byte.
pfs = replace_once(
    pfs,
    """        if size < 17 || size % 8 != 0 || name_len <= 0 || name_len > size - 16 {
            return Err("invalid PFS directory-entry length");
        }""",
    """        if size < 17 || size % 8 != 0 || name_len <= 0 || name_len + 1 > size - 16 {
            return Err("invalid PFS directory-entry length");
        }""",
    "PFS NUL-terminated dirent length",
)
pfs = replace_once(
    pfs,
    """        let raw = &blob[at + 16..at + 16 + name_len];
        if raw.contains(&0) || raw.contains(&b'/') {""",
    """        let raw = &blob[at + 16..at + 16 + name_len];
        if blob[at + 16 + name_len] != 0 || raw.contains(&0) || raw.contains(&b'/') {""",
    "PFS dirent NUL terminator validation",
)

# Replace the contiguous-only unit test with an actual five-level indirect map fixture.
pfs = replace_once(
    pfs,
    """    fn contiguous_direct_inode_blocks_are_accepted_but_gaps_are_refused() {""",
    """    fn direct_and_indirect_inode_pointer_levels_are_expanded_in_file_order() {""",
    "PFS inode pointer mapping test name",
)
pfs = replace_once(
    pfs,
    """        assert!(inode.contiguous());
        inode.direct[1] = 7;
        assert!(!inode.contiguous());
        inode.direct = [4, 5, 0, 6, 0, 0, 0, 0, 0, 0, 0, 0];
        assert!(!inode.contiguous());""",
    """        assert!(inode.contiguous());
        inode.direct[1] = 7;
        assert!(!inode.contiguous());
        inode.direct = [4, 5, 0, 6, 0, 0, 0, 0, 0, 0, 0, 0];
        assert!(!inode.contiguous());""",
    "PFS pointer-shape regression",
)

# Add a real on-image test for a 13-block file: twelve direct blocks plus one single-indirect block.
test_anchor = """    #[test]
    fn two_directories_sharing_a_block_are_refused() {"""
test = """    #[test]
    fn a_file_larger_than_twelve_blocks_uses_its_single_indirect_table() {
        let root = dir_block(&[(2, DIRENT_FILE, "large.bin")]);
        let mut data_blocks = Vec::new();
        for block in 4..16 {
            data_blocks.push((block, vec![block as u8; BS]));
        }
        let mut indirect = vec![0u8; BS];
        indirect[0..4].copy_from_slice(&17u32.to_le_bytes());
        data_blocks.push((16, indirect));
        data_blocks.push((17, vec![0xA7]));
        let mut blocks = vec![(2, dir_block(&[(1, DIRENT_DIR, "uroot")])), (3, root)];
        blocks.extend(data_blocks);
        let img = image(
            &[
                (0, 0, 0),
                (INODE_DIR, root.len() as u64, 3),
                (INODE_FILE, (12 * BS + 1) as u64, 4),
            ],
            &blocks,
            18,
        );
        let mut img = img;
        let inode_at = BS + 2 * INODE_LEN;
        for index in 0..12 {
            let block = (4 + index) as u32;
            let at = inode_at + 0x64 + index * 4;
            img[at..at + 4].copy_from_slice(&block.to_le_bytes());
        }
        img[inode_at + 0x94..inode_at + 0x98].copy_from_slice(&16u32.to_le_bytes());
        let mut src = open_image(img).unwrap();
        let bytes = src.read("large.bin").unwrap();
        assert_eq!(bytes.len(), 12 * BS + 1);
        assert_eq!(bytes[0], 4);
        assert_eq!(bytes[11 * BS], 15);
        assert_eq!(bytes[12 * BS], 0xA7);
    }

    #[test]
    fn a_file_uses_double_indirection_after_filling_the_single_indirect_table() {
        let root = dir_block(&[(2, DIRENT_FILE, "huge.bin")]);
        let mut data_blocks = Vec::new();
        for block in 4..16 {
            data_blocks.push((block, vec![block as u8; BS]));
        }
        let mut single = vec![0u8; BS];
        for index in 0..(BS / 4) {
            let pointer = (17 + index) as u32;
            single[index * 4..index * 4 + 4].copy_from_slice(&pointer.to_le_bytes());
            data_blocks.push((17 + index, vec![(17 + index) as u8; BS]));
        }
        data_blocks.push((16, single));
        let mut double_root = vec![0u8; BS];
        double_root[0..4].copy_from_slice(&1042u32.to_le_bytes());
        data_blocks.push((1041, double_root));
        let mut double_leaf = vec![0u8; BS];
        double_leaf[0..4].copy_from_slice(&1043u32.to_le_bytes());
        data_blocks.push((1042, double_leaf));
        data_blocks.push((1043, vec![0xA7]));
        let root_size = root.len() as u64;
        let mut blocks = vec![(2, dir_block(&[(1, DIRENT_DIR, "uroot")])), (3, root)];
        blocks.extend(data_blocks);
        let file_size = ((12 + BS / 4) * BS + 1) as u64;
        let img = image(
            &[
                (0, 0, 0),
                (INODE_DIR, root_size, 3),
                (INODE_FILE, file_size, 4),
            ],
            &blocks,
            1044,
        );
        let mut img = img;
        let inode_at = BS + 2 * INODE_LEN;
        for index in 0..12 {
            let pointer = (4 + index) as u32;
            let at = inode_at + 0x64 + index * 4;
            img[at..at + 4].copy_from_slice(&pointer.to_le_bytes());
        }
        img[inode_at + 0x94..inode_at + 0x98].copy_from_slice(&16u32.to_le_bytes());
        img[inode_at + 0x98..inode_at + 0x9C].copy_from_slice(&1041u32.to_le_bytes());
        let mut src = open_image(img).unwrap();
        let bytes = src.read("huge.bin").unwrap();
        assert_eq!(bytes.len(), file_size as usize);
        assert_eq!(bytes[0], 4);
        assert_eq!(bytes[12 * BS], 17);
        assert_eq!(bytes[(12 + BS / 4 - 1) * BS], 16);
        assert_eq!(bytes[(12 + BS / 4) * BS], 0xA7);
    }

    #[test]
    fn a_large_contiguous_file_uses_the_indirect_minus_one_marker() {
        let root = dir_block(&[(2, DIRENT_FILE, "run.bin")]);
        let mut blocks = vec![
            (2, dir_block(&[(1, DIRENT_DIR, "uroot")])),
            (3, root),
        ];
        for block in 4..17 {
            blocks.push((block, vec![block as u8; BS]));
        }
        let img = image(
            &[
                (0, 0, 0),
                (INODE_DIR, root.len() as u64, 3),
                (INODE_FILE, (13 * BS) as u64, 4),
            ],
            &blocks,
            17,
        );
        let mut img = img;
        let inode_at = BS + 2 * INODE_LEN;
        for index in 0..12 {
            let pointer = (4 + index) as u32;
            let at = inode_at + 0x64 + index * 4;
            img[at..at + 4].copy_from_slice(&pointer.to_le_bytes());
        }
        img[inode_at + 0x94..inode_at + 0x98].copy_from_slice(&u32::MAX.to_le_bytes());
        let mut src = open_image(img).unwrap();
        let bytes = src.read("run.bin").unwrap();
        assert_eq!(bytes.len(), 13 * BS);
        assert_eq!(bytes[0], 4);
        assert_eq!(bytes[12 * BS], 16);
    }

    #[test]
    fn a_file_with_the_minus_one_marker_reads_its_contiguous_run() {
        let root = dir_block(&[(2, DIRENT_FILE, "run.bin")]);
        let img = image(
            &[
                (0, 0, 0),
                (INODE_DIR, root.len() as u64, 3),
                (INODE_FILE, (BS + 1) as u64, 4),
            ],
            &[
                (2, dir_block(&[(1, DIRENT_DIR, "uroot")])),
                (3, root),
                (4, vec![0x31; BS]),
                (5, vec![0x42]),
            ],
            6,
        );
        let mut img = img;
        let inode_at = BS + 2 * INODE_LEN;
        img[inode_at + 0x68..inode_at + 0x6C].copy_from_slice(&u32::MAX.to_le_bytes());
        let mut src = open_image(img).unwrap();
        let bytes = src.read("run.bin").unwrap();
        assert_eq!(bytes.len(), BS + 1);
        assert!(bytes[..BS].iter().all(|byte| *byte == 0x31));
        assert_eq!(bytes[BS], 0x42);
    }

    #[test]
    fn two_directories_sharing_a_block_are_refused() {"""
pfs = replace_once(pfs, test_anchor, test, "PFS single-indirect integration test")
if "fn collect_indirect(" not in pfs or "index + 1" not in pfs:
    raise SystemExit("PFS pointer audit: five indirect levels are not connected")
if "blocks: le32(n, 0x60)" not in pfs:
    raise SystemExit("PFS pointer audit: inode block count is not parsed")
if "fragmented PFS file blocks are not supported" in pfs:
    raise SystemExit("PFS pointer audit: fragmented-file refusal remains")
if "e.base" in pfs or "base: u64" in pfs or "self.bytes(base +" in pfs:
    raise SystemExit("PFS pointer audit: a contiguous-only file read path remains")
if "self.inode_blocks(child, stored)" not in pfs:
    raise SystemExit("PFS pointer audit: file entries do not use inode block maps")
if "self.read_mapped_range(&directory_blocks, 0, inode.size)" not in pfs:
    raise SystemExit("PFS pointer audit: directories do not use inode block maps")
if "self.read_mapped_range(&mapped_blocks" not in pfs or "self.read_mapped_range(&file_blocks" not in pfs:
    raise SystemExit("PFS pointer audit: PFSC reads do not use inode block maps")
pfs_path.write_text(pfs)

