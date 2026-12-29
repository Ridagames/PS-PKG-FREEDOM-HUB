//! SAF file-descriptor bridge to Dump Forge's format-native in-place editors.
//! The provider supplies seekable descriptors; the upstream planners handle allocation,
//! inode/directory metadata and a crash-recoverable patch journal without staging the image.
use std::fs::{self, File};
use std::io::{self, Seek, SeekFrom};
use std::os::fd::FromRawFd;
use std::os::unix::fs::FileExt;
use std::path::Path;
use std::sync::atomic::AtomicBool;

use ps5_dump_forge_patch::{self, Data, Op, Syncs};

fn read_source_at(file: &File, mut offset: u64, mut out: &mut [u8]) -> io::Result<()> {
    while !out.is_empty() {
        let n = file.read_at(out, offset)?;
        if n == 0 {
            return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "replacement source ended early"));
        }
        offset = offset.checked_add(n as u64)
            .ok_or_else(|| io::Error::other("replacement source offset overflow"))?;
        out = &mut out[n..];
    }
    Ok(())
}

pub fn edit_image(
    image_fd: i32,
    replacement_fd: i32,
    journal_dir: &str,
    journal_key: &str,
    format: &str,
    operation: &str,
    internal_path: &str,
    replacement_len: u64,
) -> Result<String, String> {
    if image_fd < 0 {
        return Err("Invalid source descriptor".into());
    }
    // SAFETY: Kotlin detaches each ParcelFileDescriptor exactly once and transfers ownership here.
    let mut image = unsafe { File::from_raw_fd(image_fd) };
    let replacement = if replacement_fd >= 0 {
        // SAFETY: same ownership transfer contract as image_fd.
        Some(unsafe { File::from_raw_fd(replacement_fd) })
    } else {
        None
    };

    let needs_data = matches!(operation, "replace" | "add");
    if needs_data && replacement.is_none() {
        return Err("Replacement file descriptor is missing".into());
    }
    if !matches!(format, "ffpkg" | "ffpfs") {
        return Err("Only UFS2 (.ffpkg) and PFS (.ffpfs) are supported here".into());
    }

    let mut journal_hash = 0xcbf2_9ce4_8422_2325u64;
    for byte in journal_key.as_bytes() {
        journal_hash ^= u64::from(*byte);
        journal_hash = journal_hash.wrapping_mul(0x0000_0100_0000_01b3);
    }
    let journal_root = Path::new(journal_dir);
    fs::create_dir_all(journal_root).map_err(|e| format!("Cannot create edit journal folder: {e}"))?;
    let image_marker = journal_root.join(format!("pspkg-volume-{journal_hash:016x}.img"));
    let recovery = ps5_dump_forge_patch::recover_image(&mut image, &image_marker, Syncs::STD)
        .map_err(|e| format!("Cannot recover previous filesystem edit: {e}"))?;
    image.seek(SeekFrom::Start(0)).map_err(|e| format!("Cannot rewind filesystem image after recovery: {e}"))?;

    let op = match operation {
        "delete" => Op::Delete { path: internal_path.to_string() },
        "mkdir" => Op::Mkdir { path: internal_path.to_string() },
        "replace" | "add" => Op::Put {
            path: internal_path.to_string(),
            len: replacement_len,
            data: Data::Source { id: 1, offset: 0, len: replacement_len },
        },
        _ => return Err("Unsupported filesystem edit operation".into()),
    };

    let (writes, space) = if format == "ffpkg" {
        let (planned, space) = ps5_dump_forge_ufs2::edit::plan_sized(&mut image, &[op]);
        (planned.map_err(|findings| findings.join("\n"))?, space.map(|s| (s.needed, s.free)))
    } else {
        let planned = ps5_dump_forge_pfs::edit::plan(&mut image, &[op]);
        (planned.map_err(|findings| findings.join("\n"))?, None)
    };

    let cancel = AtomicBool::new(false);
    let mut read_source = |id: u32, offset: u64, buffer: &mut [u8]| -> io::Result<()> {
        if id != 1 {
            return Err(io::Error::new(io::ErrorKind::InvalidInput, "unknown replacement source id"));
        }
        let file = replacement.as_ref()
            .ok_or_else(|| io::Error::new(io::ErrorKind::NotFound, "replacement source is not open"))?;
        read_source_at(file, offset, buffer)
    };
    let applied = ps5_dump_forge_patch::apply(
        &mut image,
        &image_marker,
        &writes,
        &mut read_source,
        &cancel,
        Syncs::STD,
    ).map_err(|e| format!("Filesystem write failed: {e}"))?;
    applied.commit(Syncs::STD).map_err(|e| format!("Filesystem commit failed: {e}"))?;

    let mut result = serde_json::json!({
        "format": format,
        "operation": operation,
        "path": internal_path,
        "writes": writes.len(),
        "replacementLength": replacement_len,
        "recovery": format!("{recovery:?}"),
        "inPlace": true,
        "allocationEngine": if format == "ffpkg" { "UFS2 cylinder-group allocator" } else { "PFS inode-derived contiguous-run allocator" }
    });
    if let Some((needed, free)) = space {
        result["allocationNeededBytes"] = serde_json::json!(needed);
        result["allocationFreeBytes"] = serde_json::json!(free);
    }
    Ok(result.to_string())
}
