//! Read-only UFS2 superblock validation for .ffpkg filesystem images.
//! Direct file replacement is not enabled until cylinder-group/inode/block mapping
//! and allocation metadata updates are implemented.

use std::fmt;

pub const UFS2_MAGIC: u32 = 0x1954_0119;
pub const SUPERBLOCK_SIZE: usize = 8192;
pub const SUPERBLOCK_CANDIDATES: [u64; 4] = [65536, 8192, 0, 262144];
pub const MAGIC_OFFSET: usize = 0x55c;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Ufs2Error {
    TruncatedSuperblock,
    InvalidMagic,
    InvalidGeometry,
    OffsetOverflow,
    UnsupportedWrite(&'static str),
}
impl fmt::Display for Ufs2Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::TruncatedSuperblock => write!(f, "UFS2 superblock truncated"),
            Self::InvalidMagic => write!(f, "UFS2 superblock magic not found"),
            Self::InvalidGeometry => write!(f, "Invalid UFS2 filesystem geometry"),
            Self::OffsetOverflow => write!(f, "UFS2 offset arithmetic overflow"),
            Self::UnsupportedWrite(reason) => write!(f, "UFS2 edit refused: {reason}"),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Ufs2Superblock {
    pub image_offset: u64,
    pub superblock_offset: u64,
    pub block_size: u32,
    pub fragment_size: u32,
    pub fragments_per_block: u32,
    pub inode_size: u32,
    pub inodes_per_group: u32,
    pub fragments_per_group: u32,
    pub filesystem_fragments: u64,
    pub cylinder_groups: u32,
}

impl Ufs2Superblock {
    /// Parse an 8 KiB UFS2 superblock using the little-endian disk layout.
    pub fn parse(image_offset: u64, superblock_offset: u64, bytes: &[u8]) -> Result<Self, Ufs2Error> {
        if bytes.len() < SUPERBLOCK_SIZE || bytes.len() <= MAGIC_OFFSET + 4 {
            return Err(Ufs2Error::TruncatedSuperblock);
        }
        let u32at = |at: usize| u32::from_le_bytes(bytes[at..at + 4].try_into().unwrap());
        let u64at = |at: usize| u64::from_le_bytes(bytes[at..at + 8].try_into().unwrap());
        if u32at(MAGIC_OFFSET) != UFS2_MAGIC { return Err(Ufs2Error::InvalidMagic); }

        let block_size = u32at(48);
        let fragment_size = u32at(52);
        let fragments_per_block = u32at(56);
        let cylinder_groups = u32at(44);
        let inodes_per_group = u32at(184);
        let fragments_per_group = u32at(188);
        let filesystem_fragments = u64at(1080);
        let inode_size = 256u32;

        if !(4096..=65536).contains(&block_size) ||
            !(512..=8192).contains(&fragment_size) ||
            block_size % fragment_size != 0 ||
            fragments_per_block != block_size / fragment_size ||
            cylinder_groups == 0 || inodes_per_group == 0 ||
            fragments_per_group == 0 || filesystem_fragments == 0 {
            return Err(Ufs2Error::InvalidGeometry);
        }
        Ok(Self {
            image_offset, superblock_offset, block_size, fragment_size,
            fragments_per_block, inode_size, inodes_per_group,
            fragments_per_group, filesystem_fragments, cylinder_groups,
        })
    }

    /// Locate the standard superblock among the documented UFS search positions.
    /// The caller provides a bounded read closure for the selected image.
    pub fn scan(
        image_offset: u64,
        image_size: u64,
        mut read: impl FnMut(u64, usize) -> Result<Vec<u8>, String>,
    ) -> Result<Self, Ufs2Error> {
        for candidate in SUPERBLOCK_CANDIDATES {
            let end = candidate.checked_add(SUPERBLOCK_SIZE as u64).ok_or(Ufs2Error::OffsetOverflow)?;
            if end > image_size { continue; }
            let bytes = match read(candidate, SUPERBLOCK_SIZE) { Ok(v) => v, Err(_) => continue };
            if let Ok(sb) = Self::parse(image_offset, candidate, &bytes) { return Ok(sb); }
        }
        Err(Ufs2Error::InvalidMagic)
    }

    /// UFS2 allocation requires inode, cylinder-group and bitmap updates. Until those
    /// structures are handled transactionally, this image type is read-only.
    pub fn plan_add(&self, _size: u64) -> Result<(), Ufs2Error> {
        Err(Ufs2Error::UnsupportedWrite("UFS2 inode and allocation bitmap updates are not implemented"))
    }
    pub fn plan_delete(&self, _inode: u64) -> Result<(), Ufs2Error> {
        Err(Ufs2Error::UnsupportedWrite("UFS2 inode and allocation bitmap updates are not implemented"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn fixture() -> Vec<u8> {
        let mut b = vec![0u8; SUPERBLOCK_SIZE];
        b[44..48].copy_from_slice(&4u32.to_le_bytes());
        b[48..52].copy_from_slice(&32768u32.to_le_bytes());
        b[52..56].copy_from_slice(&4096u32.to_le_bytes());
        b[56..60].copy_from_slice(&8u32.to_le_bytes());
        b[184..188].copy_from_slice(&1024u32.to_le_bytes());
        b[188..192].copy_from_slice(&8192u32.to_le_bytes());
        b[1080..1088].copy_from_slice(&65536u64.to_le_bytes());
        b[MAGIC_OFFSET..MAGIC_OFFSET+4].copy_from_slice(&UFS2_MAGIC.to_le_bytes());
        b
    }
    #[test] fn parses_ufs2_superblock() {
        let sb=Ufs2Superblock::parse(0,65536,&fixture()).unwrap();
        assert_eq!(sb.block_size,32768);assert_eq!(sb.fragment_size,4096);assert_eq!(sb.inode_size,256);
    }
    #[test] fn scans_standard_superblock_offsets() {
        let bytes=fixture();
        let sb=Ufs2Superblock::scan(0,200000,|offset,len| {
            if offset==65536 {Ok(bytes[..len].to_vec())} else {Err("not here".into())}
        }).unwrap();
        assert_eq!(sb.superblock_offset,65536);
    }
    #[test] fn refuses_structural_edits_without_allocator() {
        let sb=Ufs2Superblock::parse(0,65536,&fixture()).unwrap();
        assert!(sb.plan_add(4096).is_err());assert!(sb.plan_delete(2).is_err());
    }
}
