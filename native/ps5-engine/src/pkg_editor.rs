//! Conservative PS4/PS5 PKG index reader for the independent in-place editor.
//!
//! This module deliberately does not rebuild packages. It validates the outer PKG
//! header and entry table, then emits bounded plans for same-size data replacement. The Android transaction layer separately permits shrinking and bounded growth into adjacent bytes verified to be zero.
//! Add and variable-size replacement remain disabled. Logical index deletion is
//! supported without payload reclamation; signatures/digests are not rebuilt, and
//! internal PFS mutation is outside this module.

use std::fmt;
use std::collections::HashSet;

pub const PKG_HEADER_SIZE: usize = 0x1000;
pub const PKG_TABLE_MIN_OFFSET: u64 = 0x5A0;
pub const PKG_MAGIC: u32 = 0x7f43_4e54;
/// Additional PKG header signatures accepted by the inspector (FIH and LIH).
pub const PKG_MAGICS: [u32; 3] = [PKG_MAGIC, 0x7f46_4948, 0x7f4c_4948];
pub const PKG_ENTRY_SIZE: usize = 32;
pub const MAX_ENTRY_COUNT: usize = 1_000_000;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum PkgEditError {
    TruncatedHeader,
    InvalidMagic(u32),
    InvalidEntryCount(u32),
    DuplicateEntryId(u32),
    InvalidTableRange,
    InvalidSourceRange,
    OverlappingEntries(u32, u32),
    EntryNotFound(u32),
    ProtectedMetadataEntry(u32),
    InvalidEntryName(u32),
    UnsupportedEntryFlags(u32),
    SizeMismatch { original: u64, replacement: u64 },
    UnsupportedStructuralEdit(&'static str),
}

impl fmt::Display for PkgEditError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::TruncatedHeader => write!(f, "PKG header truncated"),
            Self::InvalidMagic(v) => write!(f, "Invalid PKG magic: {v:#010x}"),
            Self::InvalidEntryCount(v) => write!(f, "Unreasonable PKG entry count: {v}"),
            Self::DuplicateEntryId(v) => write!(f, "Duplicate PKG entry ID: {v:#x}"),
            Self::InvalidTableRange => write!(f, "PKG entry table outside source bounds"),
            Self::InvalidSourceRange => write!(f, "PKG entry data outside source bounds"),
            Self::OverlappingEntries(a, b) => write!(f, "PKG entries {a:#x} and {b:#x} overlap"),
            Self::EntryNotFound(id) => write!(f, "PKG entry {id:#x} not found"),
            Self::ProtectedMetadataEntry(id) => write!(f, "PKG integrity metadata entry {id:#x} cannot be replaced as ordinary content"),
            Self::InvalidEntryName(id) => write!(f, "Invalid filename-table offset for PKG entry {id:#x}"),
            Self::UnsupportedEntryFlags(id) => write!(f, "PKG entry {id:#x} has flags requiring unsupported decryption or key handling"),
            Self::SizeMismatch { original, replacement } =>
                write!(f, "In-place replacement requires equal sizes ({original} != {replacement})"),
            Self::UnsupportedStructuralEdit(reason) => write!(f, "Unsupported PKG structural edit: {reason}"),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PkgEntry {
    pub id: u32,
    pub name_offset: u32,
    pub flags1: u32,
    pub flags2: u32,
    pub offset: u64,
    pub size: u64,
    pub table_offset: u64,
    pub name: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PkgIndex {
    pub entry_count: u32,
    pub table_offset: u64,
    pub source_size: u64,
    pub entries: Vec<PkgEntry>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct InPlacePatch {
    pub offset: u64,
    pub length: u64,
    pub entry_id: u32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PkgDeletePlan {
    pub table_offset: u64,
    pub table_length: u64,
    pub entry_index: u32,
    pub entry_id: u32,
    pub new_entry_count: u32,
}

fn be_u32(data: &[u8], offset: usize) -> Result<u32, PkgEditError> {
    let bytes = data.get(offset..offset + 4).ok_or(PkgEditError::TruncatedHeader)?;
    Ok(u32::from_be_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]))
}

impl PkgIndex {
    /// Parse the outer header and entry table. The caller supplies the source size
    /// and the table bytes read directly from the selected source file.
    pub fn parse(header: &[u8], table: &[u8], source_size: u64) -> Result<Self, PkgEditError> {
        if header.len() < PKG_HEADER_SIZE { return Err(PkgEditError::TruncatedHeader); }
        let magic = be_u32(header, 0)?;
        if !PKG_MAGICS.contains(&magic) { return Err(PkgEditError::InvalidMagic(magic)); }

        let entry_count = be_u32(header, 0x10)?;
        if entry_count as usize > MAX_ENTRY_COUNT {
            return Err(PkgEditError::InvalidEntryCount(entry_count));
        }
        let table_offset = be_u32(header, 0x18)? as u64;
        let table_len = (entry_count as u64)
            .checked_mul(PKG_ENTRY_SIZE as u64)
            .ok_or(PkgEditError::InvalidTableRange)?;
        let table_end = table_offset.checked_add(table_len).ok_or(PkgEditError::InvalidTableRange)?;
        if table_offset < PKG_TABLE_MIN_OFFSET || table_end > source_size || table.len() as u64 != table_len {
            return Err(PkgEditError::InvalidTableRange);
        }

        let mut entries = Vec::with_capacity(entry_count as usize);
        let mut ranges: Vec<(u64, u64, u32)> = Vec::with_capacity(entry_count as usize);
        let mut seen_ids = HashSet::with_capacity(entry_count as usize);
        for (index, record) in table.chunks_exact(PKG_ENTRY_SIZE).enumerate() {
            let id = be_u32(record, 0)?;
            if !seen_ids.insert(id) { return Err(PkgEditError::DuplicateEntryId(id)); }
            let name_offset = be_u32(record, 4)?;
            let flags1 = be_u32(record, 8)?;
            let flags2 = be_u32(record, 12)?;
            let offset = be_u32(record, 16)? as u64;
            let size = be_u32(record, 20)? as u64;
            let end = offset.checked_add(size).ok_or(PkgEditError::InvalidSourceRange)?;
            let overlaps_header = size > 0 && offset < PKG_HEADER_SIZE as u64;
            let overlaps_table = size > 0 && offset < table_end && end > table_offset;
            if size > 0 && (offset >= source_size || end > source_size || overlaps_header || overlaps_table) {
                return Err(PkgEditError::InvalidSourceRange);
            }
            if size > 0 { ranges.push((offset, end, id)); }
            entries.push(PkgEntry {
                id, name_offset, flags1, flags2, offset, size,
                table_offset: table_offset + (index as u64 * PKG_ENTRY_SIZE as u64), name: None,
            });
        }

        ranges.sort_unstable_by_key(|range| range.0);
        for pair in ranges.windows(2) {
            if pair[1].0 < pair[0].1 {
                return Err(PkgEditError::OverlappingEntries(pair[0].2, pair[1].2));
            }
        }
        Ok(Self { entry_count, table_offset, source_size, entries })
    }

    /// Attach the optional ID 0x200 filename table to entries using their name offsets.
    pub fn attach_names(&mut self, names: &[u8]) -> Result<(), PkgEditError> {
        for entry in &mut self.entries {
            if entry.name_offset == 0 || matches!(entry.id, 0x1 | 0x10 | 0x20 | 0x80 | 0x100 | 0x200) {
                continue;
            }
            let start = entry.name_offset as usize;
            if start >= names.len() { return Err(PkgEditError::InvalidEntryName(entry.id)); }
            let tail = &names[start..];
            let end = tail.iter().position(|byte| *byte == 0).ok_or(PkgEditError::InvalidEntryName(entry.id))?;
            let value = std::str::from_utf8(&tail[..end]).map_err(|_| PkgEditError::InvalidEntryName(entry.id))?;
            if value.is_empty() { return Err(PkgEditError::InvalidEntryName(entry.id)); }
            entry.name = Some(value.to_string());
        }
        Ok(())
    }

    pub fn find_by_name(&self, name: &str) -> Option<&PkgEntry> {
        self.entries.iter().find(|entry| entry.name.as_deref() == Some(name))
    }

    pub fn find(&self, id: u32) -> Result<&PkgEntry, PkgEditError> {
        self.entries.iter().find(|entry| entry.id == id).ok_or(PkgEditError::EntryNotFound(id))
    }

    /// Native planner for same-size data replacement. The Android editor separately supports shrinking and bounded growth into adjacent bytes verified to be zero, without relocation.
    /// The caller must invalidate/recompute package digests and signatures before
    /// claiming the resulting package is installable.
    pub fn plan_same_size_replace(&self, id: u32, replacement_size: u64) -> Result<InPlacePatch, PkgEditError> {
        if matches!(id, 0x1 | 0x10 | 0x20 | 0x80 | 0x100 | 0x200) { return Err(PkgEditError::ProtectedMetadataEntry(id)); }
        let entry = self.find(id)?;
        if entry.flags1 != 0 || entry.flags2 != 0 { return Err(PkgEditError::UnsupportedEntryFlags(id)); }
        if entry.size != replacement_size {
            return Err(PkgEditError::SizeMismatch { original: entry.size, replacement: replacement_size });
        }
        Ok(InPlacePatch { offset: entry.offset, length: entry.size, entry_id: id })
    }

    pub fn plan_add(&self, _new_size: u64) -> Result<InPlacePatch, PkgEditError> {
        Err(PkgEditError::UnsupportedStructuralEdit(
            "adding a PKG entry requires relocating/rebuilding index, digest metadata and package layout"
        ))
    }

    /// Remove one ordinary index record in place. The payload bytes remain orphaned
    /// in the package; the caller must invalidate/rebuild package integrity metadata.
    pub fn plan_delete(&self, id: u32) -> Result<PkgDeletePlan, PkgEditError> {
        if matches!(id, 0x1 | 0x10 | 0x20 | 0x80 | 0x100 | 0x200) {
            return Err(PkgEditError::ProtectedMetadataEntry(id));
        }
        if self.entry_count <= 1 {
            return Err(PkgEditError::UnsupportedStructuralEdit("refusing to remove the final PKG index entry"));
        }
        let entry = self.find(id)?;
        let entry_index = self.entries.iter().position(|candidate| candidate.id == id)
            .ok_or(PkgEditError::EntryNotFound(id))? as u32;
        Ok(PkgDeletePlan {
            table_offset: self.table_offset,
            table_length: (self.entry_count as u64) * PKG_ENTRY_SIZE as u64,
            entry_index,
            entry_id: entry.id,
            new_entry_count: self.entry_count - 1,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn fixture() -> (Vec<u8>, Vec<u8>) {
        let mut header = vec![0u8; PKG_HEADER_SIZE];
        header[0..4].copy_from_slice(&PKG_MAGIC.to_be_bytes());
        header[0x10..0x14].copy_from_slice(&1u32.to_be_bytes());
        header[0x18..0x1c].copy_from_slice(&0x1000u32.to_be_bytes());
        let mut table = vec![0u8; PKG_ENTRY_SIZE];
        table[0..4].copy_from_slice(&0x1000u32.to_be_bytes());
        table[16..20].copy_from_slice(&0x2000u32.to_be_bytes());
        table[20..24].copy_from_slice(&0x100u32.to_be_bytes());
        (header, table)
    }


    #[test]
    fn accepts_all_pkg_magics_recognized_by_the_inspector() {
        let (header, table) = fixture();
        for magic in [0x7f43_4e54u32, 0x7f46_4948, 0x7f4c_4948] {
            let mut variant = header.clone();
            variant[0..4].copy_from_slice(&magic.to_be_bytes());
            assert!(PkgIndex::parse(&variant, &table, 0x3000).is_ok());
        }
    }

    #[test]
    fn rejects_overlapping_pkg_entry_payloads() {
        let (mut header, mut table) = fixture();
        header[0x10..0x14].copy_from_slice(&2u32.to_be_bytes());
        table.resize(PKG_ENTRY_SIZE * 2, 0);
        table[32..36].copy_from_slice(&0x1001u32.to_be_bytes());
        table[48..52].copy_from_slice(&0x2080u32.to_be_bytes());
        table[52..56].copy_from_slice(&0x100u32.to_be_bytes());
        assert_eq!(PkgIndex::parse(&header, &table, 0x3000),
            Err(PkgEditError::OverlappingEntries(0x1000, 0x1001)));
    }

    #[test]
    fn parses_and_plans_same_size_replace() {
        let (header, table) = fixture();
        let index = PkgIndex::parse(&header, &table, 0x3000).unwrap();
        let patch = index.plan_same_size_replace(0x1000, 0x100).unwrap();
        assert_eq!(patch.offset, 0x2000);
        assert_eq!(patch.length, 0x100);
    }

    #[test]
    fn resolves_filename_table_offsets() {
        let (header, mut table) = fixture();
        table[4..8].copy_from_slice(&1u32.to_be_bytes());
        let mut index = PkgIndex::parse(&header, &table, 0x3000).unwrap();
        index.attach_names(b"\0sce_sys/param.sfo\0").unwrap();
        assert_eq!(index.find_by_name("sce_sys/param.sfo").unwrap().id, 0x1000);
    }

    #[test]
    fn refuses_different_size_replace() {
        let (header, table) = fixture();
        let index = PkgIndex::parse(&header, &table, 0x3000).unwrap();
        assert!(matches!(index.plan_same_size_replace(0x1000, 0x101),
            Err(PkgEditError::SizeMismatch { .. })));
    }

    #[test]
    fn refuses_out_of_bounds_entry() {
        let (header, mut table) = fixture();
        table[16..20].copy_from_slice(&0x2ff0u32.to_be_bytes());
        table[20..24].copy_from_slice(&0x100u32.to_be_bytes());
        assert_eq!(PkgIndex::parse(&header, &table, 0x3000), Err(PkgEditError::InvalidSourceRange));
    }

    #[test]
    fn refuses_duplicate_entry_ids() {
        let (mut header, mut table) = fixture();
        let second = table[..PKG_ENTRY_SIZE].to_vec();
        table.extend_from_slice(&second);
        header[0x10..0x14].copy_from_slice(&2u32.to_be_bytes());
        assert_eq!(PkgIndex::parse(&header, &table, 0x3000), Err(PkgEditError::DuplicateEntryId(0x1000)));
    }

    #[test]
    fn refuses_direct_overwrite_of_digest_metadata() {
        let (header, table) = fixture();
        let index = PkgIndex::parse(&header, &table, 0x3000).unwrap();
        assert!(matches!(index.plan_same_size_replace(0x1, 0), Err(PkgEditError::ProtectedMetadataEntry(0x1))));
    }

    #[test]
    fn refuses_direct_overwrite_of_all_known_metadata_entries() {
        let (header, mut table) = fixture();
        let mut index = PkgIndex::parse(&header, &table, 0x3000).unwrap();
        for id in [0x10u32, 0x20, 0x80, 0x100, 0x200] {
            table[0..4].copy_from_slice(&id.to_be_bytes());
            index = PkgIndex::parse(&header, &table, 0x3000).unwrap();
            assert!(matches!(index.plan_same_size_replace(id, 0x100),
                Err(PkgEditError::ProtectedMetadataEntry(found)) if found == id));
        }
    }

    #[test]
    fn plans_in_place_pkg_index_delete_without_moving_payload() {
        let (mut header, mut table) = fixture();
        header[0x10..0x14].copy_from_slice(&2u32.to_be_bytes());
        table.resize(PKG_ENTRY_SIZE * 2,0);
        table[32..36].copy_from_slice(&0x1001u32.to_be_bytes());
        table[48..52].copy_from_slice(&0x2200u32.to_be_bytes());
        table[52..56].copy_from_slice(&0x80u32.to_be_bytes());
        let index=PkgIndex::parse(&header,&table,0x3000).unwrap();
        let plan=index.plan_delete(0x1001).unwrap();
        assert_eq!(plan.table_offset,0x1000);
        assert_eq!(plan.entry_index,1);
        assert_eq!(plan.new_entry_count,1);
        assert_eq!(plan.table_length,64);
    }

    #[test]
    fn refuses_deleting_pkg_integrity_metadata() {
        let (header,table)=fixture();
        let index=PkgIndex::parse(&header,&table,0x3000).unwrap();
        assert_eq!(index.plan_delete(0x1),Err(PkgEditError::ProtectedMetadataEntry(0x1)));
    }
}
