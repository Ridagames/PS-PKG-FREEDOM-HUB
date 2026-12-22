//! UFS2 superblock, inode and directory parsing for .ffpkg filesystem images.
//! The native range planner maps validated direct data blocks only. The Android SAF editor
//! additionally resolves single-, double- and triple-indirect pointers for same-size data edits.
//! Allocation, structural add, inode reclamation and data-block reclamation remain disabled.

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
    InvalidInode,
    UnsupportedIndirectBlocks,
    OverlappingDataBlocks,
    FileRangeOutOfBounds,
    UnsupportedWrite(&'static str),
}
impl fmt::Display for Ufs2Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::TruncatedSuperblock => write!(f, "UFS2 superblock truncated"),
            Self::InvalidMagic => write!(f, "UFS2 superblock magic not found"),
            Self::InvalidGeometry => write!(f, "Invalid UFS2 filesystem geometry"),
            Self::OffsetOverflow => write!(f, "UFS2 offset arithmetic overflow"),
            Self::InvalidInode => write!(f, "Invalid UFS2 inode"),
            Self::UnsupportedIndirectBlocks => write!(f, "UFS2 file requires indirect blocks not yet supported"),
            Self::OverlappingDataBlocks => write!(f, "UFS2 inode maps multiple logical ranges onto overlapping physical data"),
            Self::FileRangeOutOfBounds => write!(f, "UFS2 file range outside file size"),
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
    pub inode_start_fragment: u32,
    pub cylinder_group_offset: u32,
    pub cylinder_group_mask: u32,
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
            !block_size.is_power_of_two() || !fragment_size.is_power_of_two() ||
            block_size % fragment_size != 0 ||
            fragments_per_block != block_size / fragment_size ||
            cylinder_groups == 0 || inodes_per_group == 0 ||
            fragments_per_group == 0 || u32at(16) >= fragments_per_group ||
            filesystem_fragments == 0 {
            return Err(Ufs2Error::InvalidGeometry);
        }
        filesystem_fragments.checked_mul(fragment_size as u64)
            .and_then(|bytes| image_offset.checked_add(bytes))
            .ok_or(Ufs2Error::OffsetOverflow)?;
        Ok(Self {
            image_offset, superblock_offset, block_size, fragment_size,
            fragments_per_block, inode_start_fragment: u32at(16),
            cylinder_group_offset: u32at(24), cylinder_group_mask: u32at(28),
            inode_size, inodes_per_group,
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
        Err(Ufs2Error::UnsupportedWrite("Native UFS2 inode reclamation is not implemented; Android can only unlink a regular-file dirent without freeing inode/data blocks"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn fixture() -> Vec<u8> {
        let mut b = vec![0u8; SUPERBLOCK_SIZE];
        b[16..20].copy_from_slice(&32u32.to_le_bytes());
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
        let sb=Ufs2Superblock::parse(0,65536,&test_ufs2_superblock_fixture()).unwrap();
        assert_eq!(sb.block_size,32768);assert_eq!(sb.fragment_size,4096);assert_eq!(sb.inode_size,256);
    }
    #[test]
    fn rejects_non_power_of_two_ufs2_block_geometry() {
        let mut bytes=fixture();
        bytes[48..52].copy_from_slice(&12288u32.to_le_bytes());
        bytes[56..60].copy_from_slice(&3u32.to_le_bytes());
        assert_eq!(Ufs2Superblock::parse(0,65536,&bytes),Err(Ufs2Error::InvalidGeometry));
    }
    #[test]
    fn rejects_ufs2_filesystem_size_overflow() {
        let mut bytes=fixture();
        bytes[1080..1088].copy_from_slice(&u64::MAX.to_le_bytes());
        assert_eq!(Ufs2Superblock::parse(0,65536,&bytes),Err(Ufs2Error::OffsetOverflow));
    }
    #[test]
    fn rejects_inode_table_start_outside_cylinder_group() {
        let mut bytes=fixture();
        bytes[16..20].copy_from_slice(&8192u32.to_le_bytes());
        assert_eq!(Ufs2Superblock::parse(0,65536,&bytes),Err(Ufs2Error::InvalidGeometry));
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
    #[test]
    fn rejects_inode_location_outside_filesystem_extent() {
        let mut bytes=fixture();
        // Keep geometry valid, but place the inode table beyond the declared filesystem extent.
        bytes[1080..1088].copy_from_slice(&16u64.to_le_bytes());
        let sb=Ufs2Superblock::parse(0,65536,&bytes).unwrap();
        assert_eq!(sb.inode_offset(0),Err(Ufs2Error::InvalidInode));
    }
    #[test]
    fn applies_ufs2_cylinder_group_skew_when_locating_inodes() {
        let mut bytes=fixture();
        bytes[24..28].copy_from_slice(&5u32.to_le_bytes());
        bytes[28..32].copy_from_slice(&0xffff_fffeu32.to_le_bytes());
        let sb=Ufs2Superblock::parse(0,65536,&bytes).unwrap();
        // Inode 1024 is the first inode of group 1.
        assert_eq!(sb.inode_offset(1024).unwrap(), (8192u64 + 5 + 32) * 4096);
    }
}


pub const UFS2_INODE_SIZE: usize = 256;
pub const UFS2_DIRECT_BLOCKS: usize = 12;
pub const UFS2_INDIRECT_BLOCKS: usize = 3;

#[derive(Debug,Clone,PartialEq,Eq)]
pub struct Ufs2Inode {
    pub mode:u16,
    pub link_count:u16,
    pub size:u64,
    pub allocated_bytes:u64,
    pub direct_fragments:[u64;UFS2_DIRECT_BLOCKS],
    pub indirect_fragments:[u64;UFS2_INDIRECT_BLOCKS],
}
#[derive(Debug,Clone,PartialEq,Eq)]
pub struct Ufs2Segment { pub source_offset:u64,pub length:u64,pub logical_offset:u64 }
impl Ufs2Inode {
    pub fn parse(bytes:&[u8])->Result<Self,Ufs2Error>{
        if bytes.len()<UFS2_INODE_SIZE{return Err(Ufs2Error::TruncatedSuperblock)}
        let u16at=|o:usize|u16::from_le_bytes(bytes[o..o+2].try_into().unwrap());
        let u64at=|o:usize|u64::from_le_bytes(bytes[o..o+8].try_into().unwrap());
        let mut direct_fragments=[0u64;UFS2_DIRECT_BLOCKS];
        let mut indirect_fragments=[0u64;UFS2_INDIRECT_BLOCKS];
        for(i,v)in direct_fragments.iter_mut().enumerate(){*v=u64at(112+i*8);}
        for(i,v)in indirect_fragments.iter_mut().enumerate(){*v=u64at(208+i*8);}
        let inode=Self{mode:u16at(0),link_count:u16at(2),size:u64at(16),allocated_bytes:u64at(24),direct_fragments,indirect_fragments};
        if inode.mode==0||inode.link_count==0{return Err(Ufs2Error::InvalidInode)}
        Ok(inode)
    }
    pub fn is_directory(&self)->bool{self.mode&0xF000==0x4000}
    pub fn is_regular_file(&self)->bool{self.mode&0xF000==0x8000}
}
impl Ufs2Superblock {
    pub fn inode_offset(&self,inode_number:u64)->Result<u64,Ufs2Error>{
        if self.inodes_per_group==0||self.fragments_per_group==0||inode_number>=self.inodes_per_group as u64*self.cylinder_groups as u64{return Err(Ufs2Error::InvalidInode)}
        let inopb=self.block_size as u64/UFS2_INODE_SIZE as u64;
        if inopb==0{return Err(Ufs2Error::InvalidGeometry)}
        let cg=inode_number/self.inodes_per_group as u64;
        let local=inode_number%self.inodes_per_group as u64;
        let block=local/inopb;
        let index=local%inopb;
        // UFS2 cylinder groups can have a skewed start. cgstart() is
        // cgbase() + cgoffset * (cg & ~cgmask); omitting this adjustment
        // silently resolves inodes in later groups to the wrong physical bytes.
        let cg_skew = cg & !(self.cylinder_group_mask as u64);
        let frag_index=(cg*self.fragments_per_group as u64)
            .checked_add(cg_skew.checked_mul(self.cylinder_group_offset as u64).ok_or(Ufs2Error::OffsetOverflow)?)
            .and_then(|v|v.checked_add(self.inode_start_fragment as u64))
            .and_then(|v|v.checked_add(block*self.fragments_per_block as u64))
            .ok_or(Ufs2Error::OffsetOverflow)?;
        let relative = frag_index.checked_mul(self.fragment_size as u64)
            .and_then(|v|v.checked_add(index.checked_mul(UFS2_INODE_SIZE as u64)?))
            .ok_or(Ufs2Error::OffsetOverflow)?;
        let offset = self.image_offset.checked_add(relative).ok_or(Ufs2Error::OffsetOverflow)?;
        let inode_end = offset.checked_add(UFS2_INODE_SIZE as u64).ok_or(Ufs2Error::OffsetOverflow)?;
        let filesystem_end = self.image_offset
            .checked_add(self.filesystem_fragments.checked_mul(self.fragment_size as u64).ok_or(Ufs2Error::OffsetOverflow)?)
            .ok_or(Ufs2Error::OffsetOverflow)?;
        if inode_end > filesystem_end { return Err(Ufs2Error::InvalidInode); }
        Ok(offset)
    }

    /// Map regular files backed entirely by direct pointers.
    pub fn map_direct_file_range(&self,inode:&Ufs2Inode,logical_offset:u64,length:u64)->Result<Vec<Ufs2Segment>,Ufs2Error>{
        if !inode.is_regular_file(){return Err(Ufs2Error::InvalidInode)}
        self.map_direct_data_range(inode,logical_offset,length)
    }

    /// Map a regular file or directory backed entirely by direct pointers.
    pub fn map_direct_data_range(&self,inode:&Ufs2Inode,logical_offset:u64,length:u64)->Result<Vec<Ufs2Segment>,Ufs2Error>{
        if length==0||logical_offset>inode.size||length>inode.size-logical_offset{return Err(Ufs2Error::FileRangeOutOfBounds)}
        let direct_capacity=(UFS2_DIRECT_BLOCKS as u64).checked_mul(self.block_size as u64).ok_or(Ufs2Error::OffsetOverflow)?;
        if inode.size>direct_capacity{return Err(Ufs2Error::UnsupportedIndirectBlocks)}
        let end=logical_offset.checked_add(length).ok_or(Ufs2Error::OffsetOverflow)?;
        let mut logical=logical_offset;let mut out=Vec::new();
        while logical<end{
            let index=(logical/self.block_size as u64) as usize;
            let within=logical%self.block_size as u64;
            let fragment=inode.direct_fragments[index];
            if fragment==0||fragment.checked_add(self.fragments_per_block as u64).filter(|end|*end<=self.filesystem_fragments).is_none(){return Err(Ufs2Error::InvalidInode)}
            let chunk=(self.block_size as u64-within).min(end-logical);
            let source_offset=self.image_offset.checked_add(fragment.checked_mul(self.fragment_size as u64).ok_or(Ufs2Error::OffsetOverflow)?)
                .and_then(|v|v.checked_add(within)).ok_or(Ufs2Error::OffsetOverflow)?;
            out.push(Ufs2Segment{source_offset,length:chunk,logical_offset:logical});logical+=chunk;
        }
        // A corrupt inode can alias two logical blocks to the same physical
        // fragments. Refuse the edit instead of overwriting another file's data.
        let mut physical: Vec<(u64,u64)> = out.iter().map(|segment| {
            (segment.source_offset, segment.source_offset.saturating_add(segment.length))
        }).collect();
        physical.sort_unstable_by_key(|range| range.0);
        if physical.windows(2).any(|pair| pair[1].0 < pair[0].1) {
            return Err(Ufs2Error::OverlappingDataBlocks);
        }
        Ok(out)
    }
}

#[derive(Debug,Clone,PartialEq,Eq)]
pub struct Ufs2Dirent { pub inode:u32,pub kind:u8,pub name:String,pub record_length:u16,pub record_offset:u64 }
#[derive(Debug,Clone,PartialEq,Eq)]
pub enum Ufs2DirError { Truncated,InvalidRecord,InvalidName,InodeOutOfRange }
impl fmt::Display for Ufs2DirError{
 fn fmt(&self,f:&mut fmt::Formatter<'_>)->fmt::Result{match self{Self::Truncated=>write!(f,"UFS2 directory record truncated"),Self::InvalidRecord=>write!(f,"Invalid UFS2 directory record"),Self::InvalidName=>write!(f,"Invalid UFS2 directory name"),Self::InodeOutOfRange=>write!(f,"UFS2 directory inode out of range")}}
}
impl Ufs2Dirent{
 pub fn parse_all(bytes:&[u8],inode_limit:u64)->Result<Vec<Self>,Ufs2DirError>{
  let mut out=Vec::new();let mut offset=0usize;
  while offset<bytes.len(){
   if bytes.len()-offset<8{return Err(Ufs2DirError::Truncated)}
   let ino=u32::from_le_bytes(bytes[offset..offset+4].try_into().unwrap());
   let reclen=u16::from_le_bytes(bytes[offset+4..offset+6].try_into().unwrap());
   if ino==0&&reclen==0&&bytes[offset..].iter().all(|b|*b==0){break}
   let kind=bytes[offset+6];let namelen=bytes[offset+7] as usize;
   if reclen<8||reclen%4!=0||reclen as usize>bytes.len()-offset||8+namelen+1>reclen as usize{return Err(Ufs2DirError::InvalidRecord)}
   if ino==0{offset+=reclen as usize;continue}
   if namelen==0{return Err(Ufs2DirError::InvalidName)}
   if ino as u64>=inode_limit{return Err(Ufs2DirError::InodeOutOfRange)}
   let raw=&bytes[offset+8..offset+8+namelen];
   if bytes[offset+8+namelen]!=0||raw.contains(&0){return Err(Ufs2DirError::InvalidName)}
   let name=std::str::from_utf8(raw).map_err(|_|Ufs2DirError::InvalidName)?.to_string();
   out.push(Self{inode:ino,kind,name,record_length:reclen,record_offset:offset as u64});offset+=reclen as usize;
  }Ok(out)
 }
}

#[cfg(test)]
fn test_ufs2_superblock_fixture() -> Vec<u8> {
    let mut bytes=vec![0u8;SUPERBLOCK_SIZE];
    bytes[16..20].copy_from_slice(&32u32.to_le_bytes());
    bytes[44..48].copy_from_slice(&4u32.to_le_bytes());
    bytes[48..52].copy_from_slice(&32768u32.to_le_bytes());
    bytes[52..56].copy_from_slice(&4096u32.to_le_bytes());
    bytes[56..60].copy_from_slice(&8u32.to_le_bytes());
    bytes[184..188].copy_from_slice(&1024u32.to_le_bytes());
    bytes[188..192].copy_from_slice(&8192u32.to_le_bytes());
    bytes[1080..1088].copy_from_slice(&65536u64.to_le_bytes());
    bytes[MAGIC_OFFSET..MAGIC_OFFSET+4].copy_from_slice(&UFS2_MAGIC.to_le_bytes());
    bytes
}

#[cfg(test)]
mod inode_mapping_tests {
    use super::*;
    fn fixture() -> Vec<u8> {
        let mut b=vec![0u8;SUPERBLOCK_SIZE];
        b[16..20].copy_from_slice(&32u32.to_le_bytes());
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
    #[test]
    fn computes_inode_location_and_direct_file_segments() {
        let sb=Ufs2Superblock::parse(0,65536,&test_ufs2_superblock_fixture()).unwrap();
        assert_eq!(sb.inode_offset(0).unwrap(),32*4096);
        let mut bytes=vec![0u8;UFS2_INODE_SIZE];
        bytes[0..2].copy_from_slice(&0x8000u16.to_le_bytes());
        bytes[2..4].copy_from_slice(&1u16.to_le_bytes());
        bytes[16..24].copy_from_slice(&4096u64.to_le_bytes());
        bytes[112..120].copy_from_slice(&16u64.to_le_bytes());
        let inode=Ufs2Inode::parse(&bytes).unwrap();
        let segments=sb.map_direct_file_range(&inode,0,4096).unwrap();
        assert_eq!(segments.len(),1);assert_eq!(segments[0].source_offset,16*4096);assert_eq!(segments[0].length,4096);
    }
    #[test]
    fn skips_unused_ufs2_records_and_preserves_following_record_offset() {
        let mut bytes=vec![0u8;24];
        bytes[4..6].copy_from_slice(&12u16.to_le_bytes());
        bytes[12..16].copy_from_slice(&7u32.to_le_bytes());
        bytes[16..18].copy_from_slice(&12u16.to_le_bytes());
        bytes[18]=8;
        bytes[19]=1;
        bytes[20]=b'x';
        bytes[21]=0;
        let entries=Ufs2Dirent::parse_all(&bytes,10).unwrap();
        assert_eq!(entries.len(),1);
        assert_eq!(entries[0].inode,7);
        assert_eq!(entries[0].name,"x");
        assert_eq!(entries[0].record_offset,12);
    }
    #[test]
    fn rejects_empty_ufs2_directory_name() {
        let mut bytes=vec![0u8;12];
        bytes[0..4].copy_from_slice(&1u32.to_le_bytes());
        bytes[4..6].copy_from_slice(&12u16.to_le_bytes());
        bytes[6]=8;
        bytes[7]=0;
        assert_eq!(Ufs2Dirent::parse_all(&bytes,10),Err(Ufs2DirError::InvalidName));
    }

    #[test]
    fn refuses_inode_with_aliased_physical_data_blocks() {
        let sb=Ufs2Superblock::parse(0,65536,&test_ufs2_superblock_fixture()).unwrap();
        let mut bytes=vec![0u8;UFS2_INODE_SIZE];
        bytes[0..2].copy_from_slice(&0x8000u16.to_le_bytes());
        bytes[2..4].copy_from_slice(&1u16.to_le_bytes());
        bytes[16..24].copy_from_slice(&(sb.block_size as u64*2).to_le_bytes());
        bytes[112..120].copy_from_slice(&100u64.to_le_bytes());
        bytes[120..128].copy_from_slice(&100u64.to_le_bytes());
        let inode=Ufs2Inode::parse(&bytes).unwrap();
        assert_eq!(
            sb.map_direct_file_range(&inode,0,sb.block_size as u64*2),
            Err(Ufs2Error::OverlappingDataBlocks)
        );
    }

    #[test]
    fn refuses_indirect_file_layout() {
        let sb=Ufs2Superblock::parse(0,65536,&test_ufs2_superblock_fixture()).unwrap();
        let mut bytes=vec![0u8;UFS2_INODE_SIZE];
        bytes[0..2].copy_from_slice(&0x8000u16.to_le_bytes());
        bytes[2..4].copy_from_slice(&1u16.to_le_bytes());
        bytes[16..24].copy_from_slice(&(13u64*32768).to_le_bytes());
        let inode=Ufs2Inode::parse(&bytes).unwrap();
        assert_eq!(sb.map_direct_file_range(&inode,0,4096),Err(Ufs2Error::UnsupportedIndirectBlocks));
    }
}

#[cfg(test)]
mod dirent_tests {
    use super::*;
    #[test]
    fn parses_ufs2_directory_records() {
        let mut bytes=vec![0u8;12];
        bytes[0..4].copy_from_slice(&7u32.to_le_bytes());
        bytes[4..6].copy_from_slice(&12u16.to_le_bytes());
        bytes[6]=8;
        bytes[7]=3;
        bytes[8..11].copy_from_slice(b"abc");
        let entries=Ufs2Dirent::parse_all(&bytes,100).unwrap();
        assert_eq!(entries[0].inode,7);assert_eq!(entries[0].name,"abc");assert_eq!(entries[0].record_offset,0);
    }
}
