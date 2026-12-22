//! exFAT directory-entry parser for direct editing of PS4/PS5 dump volumes.
//! This layer only validates metadata sets; cluster allocation and writes are handled
//! by a separate volume transaction layer and are intentionally not guessed here.

use std::fmt;

pub const ENTRY_SIZE: usize = 32;
pub const FILE_ENTRY: u8 = 0x85;
pub const STREAM_ENTRY: u8 = 0xC0;
pub const NAME_ENTRY: u8 = 0xC1;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ExfatError {
    TruncatedEntrySet,
    InvalidPrimary,
    InvalidSecondaryCount(u8),
    InvalidSecondaryType { index: usize, kind: u8 },
    ChecksumMismatch { expected: u16, actual: u16 },
    InvalidUtf16Name,
    InvalidDataLength { valid: u64, data: u64 },
    InvalidStreamFlags(u8),
}

impl fmt::Display for ExfatError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::TruncatedEntrySet => write!(f, "Truncated exFAT directory entry set"),
            Self::InvalidPrimary => write!(f, "Invalid exFAT file primary entry"),
            Self::InvalidSecondaryCount(n) => write!(f, "Invalid exFAT secondary count: {n}"),
            Self::InvalidSecondaryType { index, kind } =>
                write!(f, "Invalid exFAT secondary entry {index}: {kind:#04x}"),
            Self::ChecksumMismatch { expected, actual } =>
                write!(f, "exFAT entry-set checksum mismatch ({expected:#06x} != {actual:#06x})"),
            Self::InvalidUtf16Name => write!(f, "Invalid UTF-16 filename in exFAT entry set"),
            Self::InvalidDataLength { valid, data } => write!(f, "Invalid exFAT stream lengths: valid data length {valid} exceeds data length {data}"),
            Self::InvalidStreamFlags(flags) => write!(f, "Unsupported or invalid exFAT stream flags: {flags:#04x}"),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ExfatFileEntry {
    pub attributes: u16,
    pub first_cluster: u32,
    pub data_length: u64,
    pub valid_data_length: u64,
    pub no_fat_chain: bool,
    pub name: String,
    pub secondary_count: u8,
    pub checksum: u16,
}

pub fn entry_set_checksum(set: &[u8]) -> Result<u16, ExfatError> {
    if set.is_empty() || set.len() % ENTRY_SIZE != 0 { return Err(ExfatError::TruncatedEntrySet); }
    let mut sum = 0u16;
    for (index, byte) in set.iter().enumerate() {
        // The SetChecksum field in the primary entry (bytes 2 and 3) is excluded.
        if index == 2 || index == 3 { continue; }
        sum = sum.rotate_right(1).wrapping_add(*byte as u16);
    }
    Ok(sum)
}

fn le_u16(data: &[u8], at: usize) -> u16 {
    u16::from_le_bytes([data[at], data[at + 1]])
}
fn le_u32(data: &[u8], at: usize) -> u32 {
    u32::from_le_bytes([data[at], data[at + 1], data[at + 2], data[at + 3]])
}
fn le_u64(data: &[u8], at: usize) -> u64 {
    u64::from_le_bytes(data[at..at + 8].try_into().expect("fixed-width field"))
}

impl ExfatFileEntry {
    pub fn parse(set: &[u8]) -> Result<Self, ExfatError> {
        if set.len() < ENTRY_SIZE { return Err(ExfatError::TruncatedEntrySet); }
        let primary = &set[..ENTRY_SIZE];
        if primary[0] != FILE_ENTRY { return Err(ExfatError::InvalidPrimary); }
        let secondary_count = primary[1];
        if !(2..=18).contains(&secondary_count) {
            return Err(ExfatError::InvalidSecondaryCount(secondary_count));
        }
        let required = (secondary_count as usize + 1) * ENTRY_SIZE;
        if set.len() != required { return Err(ExfatError::TruncatedEntrySet); }
        let expected = le_u16(primary, 2);
        let actual = entry_set_checksum(set)?;
        if expected != actual { return Err(ExfatError::ChecksumMismatch { expected, actual }); }

        let stream = &set[ENTRY_SIZE..ENTRY_SIZE * 2];
        if stream[0] != STREAM_ENTRY {
            return Err(ExfatError::InvalidSecondaryType { index: 0, kind: stream[0] });
        }
        let stream_flags = stream[1];
        // Bits 2..7 are reserved. A non-empty stream must declare an allocation.
        if stream_flags & !0x03 != 0 ||
            (stream_flags & 0x02 != 0 && stream_flags & 0x01 == 0) ||
            (le_u64(stream, 24) > 0 && stream_flags & 0x01 == 0) {
            return Err(ExfatError::InvalidStreamFlags(stream_flags));
        }
        let valid_data_length = le_u64(stream, 8);
        let data_length = le_u64(stream, 24);
        if valid_data_length > data_length {
            return Err(ExfatError::InvalidDataLength { valid: valid_data_length, data: data_length });
        }
        // NameLength is authoritative: a valid entry set may also contain benign
        // secondary extension records between filename records. Do not mistake
        // their payload for UTF-16 filename characters.
        let name_length = stream[3] as usize;
        if name_length == 0 || name_length > 255 {
            return Err(ExfatError::InvalidUtf16Name);
        }
        let mut units = Vec::with_capacity(name_length);
        let mut name_entry_count = 0usize;
        for index in 1..=secondary_count as usize {
            let item = &set[index * ENTRY_SIZE..(index + 1) * ENTRY_SIZE];
            match item[0] {
                STREAM_ENTRY if index == 1 => {
                    // The stream extension is the mandatory first secondary entry;
                    // it was already validated above and is not part of the filename.
                }
                NAME_ENTRY => {
                    name_entry_count += 1;
                    for pair in item[2..].chunks_exact(2) {
                        let unit = u16::from_le_bytes([pair[0], pair[1]]);
                        if units.len() < name_length {
                            units.push(unit);
                        } else if unit != 0 {
                            // Unused filename slots in the final name entry must be zero.
                            return Err(ExfatError::InvalidUtf16Name);
                        }
                    }
                }
                kind if kind & 0xC0 == 0xC0 && kind & 0x20 != 0 => {
                    // In-use, secondary, benign vendor extension: safely skip.
                }
                kind => return Err(ExfatError::InvalidSecondaryType { index, kind }),
            }
        }
        let expected_name_entries = (name_length + 14) / 15;
        if units.len() != name_length || name_entry_count != expected_name_entries {
            return Err(ExfatError::InvalidUtf16Name);
        }
        let name = String::from_utf16(&units).map_err(|_| ExfatError::InvalidUtf16Name)?;
        Ok(Self {
            attributes: le_u16(primary, 4),
            first_cluster: le_u32(stream, 20),
            valid_data_length: le_u64(stream, 8),
            no_fat_chain: stream[1] & 0x02 != 0,
            data_length: le_u64(stream, 24),
            name,
            secondary_count,
            checksum: expected,
        })
    }

    /// Build a checksum-updated copy of the metadata set after an in-place metadata edit.
    /// The caller still must update allocation bitmap/FAT and volume boot checksums as needed.
    pub fn refresh_checksum(set: &mut [u8]) -> Result<u16, ExfatError> {
        if set.len() < ENTRY_SIZE || set.len() % ENTRY_SIZE != 0 {
            return Err(ExfatError::TruncatedEntrySet);
        }
        set[2] = 0;
        set[3] = 0;
        let checksum = entry_set_checksum(set)?;
        set[2..4].copy_from_slice(&checksum.to_le_bytes());
        Ok(checksum)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_file_entry_set_and_name() {
        let mut set = vec![0u8; 3 * ENTRY_SIZE];
        set[0] = FILE_ENTRY;
        set[1] = 2;
        set[4..6].copy_from_slice(&0x20u16.to_le_bytes());
        set[ENTRY_SIZE] = STREAM_ENTRY;
        set[ENTRY_SIZE + 1] = 0x03;
        set[ENTRY_SIZE + 3] = 1;
        set[ENTRY_SIZE + 20..ENTRY_SIZE + 24].copy_from_slice(&5u32.to_le_bytes());
        set[ENTRY_SIZE + 24..ENTRY_SIZE + 32].copy_from_slice(&4u64.to_le_bytes());
        set[2 * ENTRY_SIZE] = NAME_ENTRY;
        set[2 * ENTRY_SIZE + 2..2 * ENTRY_SIZE + 4].copy_from_slice(&(b'A' as u16).to_le_bytes());
        ExfatFileEntry::refresh_checksum(&mut set).unwrap();
        let entry = ExfatFileEntry::parse(&set).unwrap();
        assert_eq!(entry.name, "A");
        assert_eq!(entry.first_cluster, 5);
        assert_eq!(entry.data_length, 4);
        assert!(entry.no_fat_chain);
    }

    #[test]
    fn accepts_benign_secondary_extension_without_treating_it_as_name() {
        let mut set = vec![0u8; 4 * ENTRY_SIZE];
        set[0] = FILE_ENTRY;
        set[1] = 3;
        set[ENTRY_SIZE] = STREAM_ENTRY;
        set[ENTRY_SIZE + 1] = 0x01;
        set[ENTRY_SIZE + 3] = 1;
        set[ENTRY_SIZE + 20..ENTRY_SIZE + 24].copy_from_slice(&5u32.to_le_bytes());
        set[ENTRY_SIZE + 24..ENTRY_SIZE + 32].copy_from_slice(&4u64.to_le_bytes());
        set[2 * ENTRY_SIZE] = 0xE2; // In-use, secondary, benign extension.
        set[2 * ENTRY_SIZE + 2..2 * ENTRY_SIZE + 4].copy_from_slice(&0xFFFFu16.to_le_bytes());
        set[3 * ENTRY_SIZE] = NAME_ENTRY;
        set[3 * ENTRY_SIZE + 2..3 * ENTRY_SIZE + 4]
            .copy_from_slice(&(b'Z' as u16).to_le_bytes());
        ExfatFileEntry::refresh_checksum(&mut set).unwrap();
        let entry = ExfatFileEntry::parse(&set).unwrap();
        assert_eq!(entry.name, "Z");
    }

    #[test]
    fn rejects_unknown_critical_secondary_entry() {
        let mut set = vec![0u8; 4 * ENTRY_SIZE];
        set[0] = FILE_ENTRY;
        set[1] = 3;
        set[ENTRY_SIZE] = STREAM_ENTRY;
        set[ENTRY_SIZE + 1] = 0x01;
        set[ENTRY_SIZE + 3] = 1;
        set[2 * ENTRY_SIZE] = 0xC2; // Unknown critical secondary.
        set[3 * ENTRY_SIZE] = NAME_ENTRY;
        set[3 * ENTRY_SIZE + 2..3 * ENTRY_SIZE + 4]
            .copy_from_slice(&(b'Z' as u16).to_le_bytes());
        ExfatFileEntry::refresh_checksum(&mut set).unwrap();
        assert!(matches!(
            ExfatFileEntry::parse(&set),
            Err(ExfatError::InvalidSecondaryType { kind: 0xC2, .. })
        ));
    }

    #[test]
    fn rejects_valid_data_length_larger_than_data_length() {
        let mut set = vec![0u8; 3 * ENTRY_SIZE];
        set[0] = FILE_ENTRY;
        set[1] = 2;
        set[ENTRY_SIZE] = STREAM_ENTRY;
        set[ENTRY_SIZE + 1] = 0x01;
        set[ENTRY_SIZE + 3] = 1;
        set[ENTRY_SIZE + 8..ENTRY_SIZE + 16].copy_from_slice(&5u64.to_le_bytes());
        set[ENTRY_SIZE + 24..ENTRY_SIZE + 32].copy_from_slice(&4u64.to_le_bytes());
        set[2 * ENTRY_SIZE] = NAME_ENTRY;
        set[2 * ENTRY_SIZE + 2..2 * ENTRY_SIZE + 4]
            .copy_from_slice(&(b'X' as u16).to_le_bytes());
        ExfatFileEntry::refresh_checksum(&mut set).unwrap();
        assert!(matches!(
            ExfatFileEntry::parse(&set),
            Err(ExfatError::InvalidDataLength { valid: 5, data: 4 })
        ));
    }

    #[test]
    fn rejects_no_fat_chain_without_allocation_possible() {
        let mut set = vec![0u8; 3 * ENTRY_SIZE];
        set[0] = FILE_ENTRY;
        set[1] = 2;
        set[ENTRY_SIZE] = STREAM_ENTRY;
        set[ENTRY_SIZE + 1] = 0x02;
        set[ENTRY_SIZE + 3] = 1;
        set[2 * ENTRY_SIZE] = NAME_ENTRY;
        set[2 * ENTRY_SIZE + 2..2 * ENTRY_SIZE + 4]
            .copy_from_slice(&(b'X' as u16).to_le_bytes());
        ExfatFileEntry::refresh_checksum(&mut set).unwrap();
        assert!(matches!(
            ExfatFileEntry::parse(&set),
            Err(ExfatError::InvalidStreamFlags(0x02))
        ));
    }

    #[test]
    fn rejects_nonempty_stream_without_allocation_flag() {
        let mut set = vec![0u8; 3 * ENTRY_SIZE];
        set[0] = FILE_ENTRY;
        set[1] = 2;
        set[ENTRY_SIZE] = STREAM_ENTRY;
        set[ENTRY_SIZE + 3] = 1;
        set[ENTRY_SIZE + 24..ENTRY_SIZE + 32].copy_from_slice(&4u64.to_le_bytes());
        set[2 * ENTRY_SIZE] = NAME_ENTRY;
        set[2 * ENTRY_SIZE + 2..2 * ENTRY_SIZE + 4]
            .copy_from_slice(&(b'X' as u16).to_le_bytes());
        ExfatFileEntry::refresh_checksum(&mut set).unwrap();
        assert!(matches!(
            ExfatFileEntry::parse(&set),
            Err(ExfatError::InvalidStreamFlags(0))
        ));
    }

    #[test]
    fn rejects_nonzero_padding_after_filename_length() {
        let mut set = vec![0u8; 3 * ENTRY_SIZE];
        set[0] = FILE_ENTRY;
        set[1] = 2;
        set[ENTRY_SIZE] = STREAM_ENTRY;
        set[ENTRY_SIZE + 1] = 0x01;
        set[ENTRY_SIZE + 3] = 1;
        set[ENTRY_SIZE + 24..ENTRY_SIZE + 32].copy_from_slice(&1u64.to_le_bytes());
        set[2 * ENTRY_SIZE] = NAME_ENTRY;
        set[2 * ENTRY_SIZE + 2..2 * ENTRY_SIZE + 4]
            .copy_from_slice(&(b'X' as u16).to_le_bytes());
        set[2 * ENTRY_SIZE + 4..2 * ENTRY_SIZE + 6]
            .copy_from_slice(&(b'Y' as u16).to_le_bytes());
        ExfatFileEntry::refresh_checksum(&mut set).unwrap();
        assert_eq!(ExfatFileEntry::parse(&set), Err(ExfatError::InvalidUtf16Name));
    }

    #[test]
    fn rejects_bad_checksum() {
        let mut set = vec![0u8; 3 * ENTRY_SIZE];
        set[0] = FILE_ENTRY;
        set[1] = 2;
        set[ENTRY_SIZE] = STREAM_ENTRY;
        set[2 * ENTRY_SIZE] = NAME_ENTRY;
        assert!(matches!(ExfatFileEntry::parse(&set), Err(ExfatError::ChecksumMismatch { .. })));
    }
}


#[derive(Debug,Clone,PartialEq,Eq)]
pub struct ExfatDirectoryEntry {
    pub record_offset: u64,
    pub entry: ExfatFileEntry,
}

#[derive(Debug,Clone,PartialEq,Eq)]
pub enum ExfatDirectoryError { Truncated,InvalidSet(ExfatError) }
impl fmt::Display for ExfatDirectoryError {
    fn fmt(&self,f:&mut fmt::Formatter<'_>)->fmt::Result { match self {
        Self::Truncated=>write!(f,"Truncated exFAT directory entry"),
        Self::InvalidSet(e)=>write!(f,"Invalid exFAT file entry set: {e}")
    }}
}


/// Active allocation-bitmap directory entry (single-FAT exFAT only).
#[derive(Debug,Clone,PartialEq,Eq)]
pub struct ExfatBitmapEntry { pub first_cluster:u32, pub data_length:u64 }
#[derive(Debug,Clone,PartialEq,Eq)]
pub enum ExfatBitmapError { Truncated,InvalidFlags(u8),NonZeroReserved,InvalidCluster,InvalidLength,Duplicate }
impl fmt::Display for ExfatBitmapError {
 fn fmt(&self,f:&mut fmt::Formatter<'_>)->fmt::Result { match self {
  Self::Truncated=>write!(f,"Truncated exFAT allocation bitmap entry"),
  Self::InvalidFlags(v)=>write!(f,"Unsupported exFAT allocation bitmap flags: {v:#04x}"),
  Self::NonZeroReserved=>write!(f,"Non-zero reserved bytes in exFAT allocation bitmap entry"),
  Self::InvalidCluster=>write!(f,"Invalid exFAT allocation bitmap first cluster"),
  Self::InvalidLength=>write!(f,"Invalid exFAT allocation bitmap length"),
  Self::Duplicate=>write!(f,"Multiple active exFAT allocation bitmaps found")
 }}
}
/// Locate and validate the one active bitmap required by a single-FAT volume.
pub fn parse_active_allocation_bitmap(bytes:&[u8],cluster_count:u32)->Result<ExfatBitmapEntry,ExfatBitmapError>{
 if cluster_count==0 || cluster_count>0xFFFF_FFF5 { return Err(ExfatBitmapError::InvalidLength); }
 let required=(cluster_count as u64+7)/8;
 let mut found:Option<ExfatBitmapEntry>=None;
 let mut offset=0usize;
 while offset+ENTRY_SIZE<=bytes.len() {
  let kind=bytes[offset];
  if kind==0 { break; }
  if kind==0x81 {
   let flags=bytes[offset+1];
   if flags!=0 { return Err(ExfatBitmapError::InvalidFlags(flags)); }
   if bytes[offset+2..offset+20].iter().any(|b|*b!=0) { return Err(ExfatBitmapError::NonZeroReserved); }
   let first_cluster=u32::from_le_bytes(bytes[offset+20..offset+24].try_into().unwrap());
   let data_length=u64::from_le_bytes(bytes[offset+24..offset+32].try_into().unwrap());
   if first_cluster<2 || first_cluster>=cluster_count+2 { return Err(ExfatBitmapError::InvalidCluster); }
   if data_length!=required { return Err(ExfatBitmapError::InvalidLength); }
   if found.is_some() { return Err(ExfatBitmapError::Duplicate); }
   found=Some(ExfatBitmapEntry{first_cluster,data_length});
  }
  offset+=ENTRY_SIZE;
 }
 found.ok_or(ExfatBitmapError::InvalidLength)
}

/// Parse active file/directory entry sets from one logical directory byte range.
pub fn parse_directory_entries(bytes:&[u8])->Result<Vec<ExfatDirectoryEntry>,ExfatDirectoryError>{
    let mut result=Vec::new();
    let mut offset=0usize;
    while offset+ENTRY_SIZE<=bytes.len(){
        let kind=bytes[offset];
        if kind==0x00 { break; }
        if kind==FILE_ENTRY {
            let secondary_count=bytes[offset+1] as usize;
            let set_size=(secondary_count+1).checked_mul(ENTRY_SIZE).ok_or(ExfatDirectoryError::Truncated)?;
            if offset+set_size>bytes.len(){return Err(ExfatDirectoryError::Truncated)}
            let entry=ExfatFileEntry::parse(&bytes[offset..offset+set_size]).map_err(ExfatDirectoryError::InvalidSet)?;
            result.push(ExfatDirectoryEntry{record_offset:offset as u64,entry});
            offset+=set_size;
        } else {
            offset+=ENTRY_SIZE;
        }
    }
    if offset<bytes.len() && bytes.len()-offset<ENTRY_SIZE && bytes[offset..].iter().any(|b|*b!=0) {
        return Err(ExfatDirectoryError::Truncated);
    }
    Ok(result)
}

#[cfg(test)]
mod directory_tests {
    use super::*;
    
 #[test] fn parses_single_fat_allocation_bitmap_entry(){
  let mut dir=vec![0u8;ENTRY_SIZE];
  dir[0]=0x81;dir[1]=0;dir[20..24].copy_from_slice(&7u32.to_le_bytes());dir[24..32].copy_from_slice(&2u64.to_le_bytes());
  assert_eq!(parse_active_allocation_bitmap(&dir,16).unwrap(),ExfatBitmapEntry{first_cluster:7,data_length:2});
 }
 #[test] fn rejects_bitmap_with_fat_selector_or_reserved_flags(){
  let mut dir=vec![0u8;ENTRY_SIZE];dir[0]=0x81;dir[1]=1;dir[20..24].copy_from_slice(&7u32.to_le_bytes());dir[24..32].copy_from_slice(&2u64.to_le_bytes());
  assert_eq!(parse_active_allocation_bitmap(&dir,16),Err(ExfatBitmapError::InvalidFlags(1)));
 }
 #[test] fn rejects_bitmap_with_wrong_data_length(){
  let mut dir=vec![0u8;ENTRY_SIZE];dir[0]=0x81;dir[20..24].copy_from_slice(&7u32.to_le_bytes());dir[24..32].copy_from_slice(&1u64.to_le_bytes());
  assert_eq!(parse_active_allocation_bitmap(&dir,16),Err(ExfatBitmapError::InvalidLength));
 }
 #[test] fn rejects_duplicate_active_bitmaps(){
  let mut dir=vec![0u8;ENTRY_SIZE*2];for offset in [0usize,ENTRY_SIZE]{dir[offset]=0x81;dir[offset+20..offset+24].copy_from_slice(&7u32.to_le_bytes());dir[offset+24..offset+32].copy_from_slice(&2u64.to_le_bytes());}
  assert_eq!(parse_active_allocation_bitmap(&dir,16),Err(ExfatBitmapError::Duplicate));
 }
 #[test]
    fn finds_active_directory_entries() {
        let mut bytes=vec![0u8;4*ENTRY_SIZE];
        bytes[0]=FILE_ENTRY;bytes[1]=2;
        bytes[ENTRY_SIZE]=STREAM_ENTRY;
        bytes[ENTRY_SIZE+1]=0x01;
        bytes[ENTRY_SIZE+3]=1;
        bytes[ENTRY_SIZE+20..ENTRY_SIZE+24].copy_from_slice(&7u32.to_le_bytes());
        bytes[ENTRY_SIZE+24..ENTRY_SIZE+32].copy_from_slice(&12u64.to_le_bytes());
        bytes[2*ENTRY_SIZE]=NAME_ENTRY;
        bytes[2*ENTRY_SIZE+2..2*ENTRY_SIZE+4].copy_from_slice(&(b'X' as u16).to_le_bytes());
        ExfatFileEntry::refresh_checksum(&mut bytes[..3*ENTRY_SIZE]).unwrap();
        let entries=parse_directory_entries(&bytes).unwrap();
        assert_eq!(entries.len(),1);assert_eq!(entries[0].entry.name,"X");assert_eq!(entries[0].record_offset,0);
    }
}
