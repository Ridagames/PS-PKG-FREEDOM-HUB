from pathlib import Path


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
    """        if inode.mode & INODE_DIR == 0 || !budget.inodes.insert(dir) {
            return Ok(());
        }""",
    """        if inode.mode & INODE_DIR == 0 {
            return Err(self.bad(&format!("directory {prefix}: inode {dir} is not a directory")));
        }
        if !budget.inodes.insert(dir) {
            return Err(self.bad(&format!("directory {prefix}: directory inode {dir} is linked more than once")));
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
        if size > in_block || at.checked_add(size).is_none_or(|end| end > blob.len()) {
            return Err("PFS directory entry extends beyond its block or directory");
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
    fn two_directories_sharing_a_block_are_refused() {"""
pfs = replace_once(pfs, test_anchor, tests, "PFS no-silent-skip tests")
pfs_path.write_text(pfs)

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
    """        let tree = crate::net::open(path, kind, cancel)?;
        return Ok(Box::new(JunkFiltered::new(tree)));""",
    """        return crate::net::open(path, kind, cancel);""",
    "Convert remote filter boundary",
)
convert = replace_once(
    convert,
    "Ok(Box::new(JunkFiltered::new(image)))",
    "Ok(image)",
    "Convert local filter boundary",
)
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
]:
    if inspect.count(old) != expected:
        raise SystemExit(f"{label}: expected {expected} anchors, found {inspect.count(old)}")
    inspect = inspect.replace(old, new)
inspect_path.write_text(inspect)

print("Reader audit patch applied: PFS records are strict, active names are retained, and Inspector reads unfiltered trees while conversion filtering remains unchanged.")
