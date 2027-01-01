//! PFS reader and conservative replacement support for .ffpfs images.
//! The Rust structural planners remain disabled; Android Kotlin supports direct and bounded
//! single-indirect data mapping plus regular-file directory-record compaction and link-count
//! decrement without inode/data reclamation.
//! Add/allocation, indirect-block allocation, and signature/hash updates remain disabled.

use std::fmt;
pub const PFS_MAGIC: u64 = 20_130_315;
pub const PFS_HEADER_SIZE: usize = 0x50;
pub const MODE_SIGNED: u16 = 1 << 0;
pub const MODE_INODE64: u16 = 1 << 1;
pub const MODE_ENCRYPTED: u16 = 1 << 2;
pub const MODE_CASE_INSENSITIVE: u16 = 1 << 3;

#[derive(Debug,Clone,PartialEq,Eq)]
pub enum PfsError { TruncatedHeader,InvalidMagic,InvalidVersion,InvalidBlockSize,InvalidGeometry,UnsupportedInodeMode,UnsupportedEdit(&'static str) }
impl fmt::Display for PfsError {
 fn fmt(&self,f:&mut fmt::Formatter<'_>)->fmt::Result { match self {
 Self::TruncatedHeader=>write!(f,"PFS header truncated"),Self::InvalidMagic=>write!(f,"PFS magic mismatch"),
 Self::InvalidVersion=>write!(f,"Unsupported PFS version"),Self::InvalidBlockSize=>write!(f,"Invalid PFS block size"),
 Self::InvalidGeometry=>write!(f,"Invalid PFS geometry"),Self::UnsupportedInodeMode=>write!(f,"Unsupported PFS inode encoding or encryption"),Self::UnsupportedEdit(s)=>write!(f,"PFS edit refused: {s}")
 }}
}
#[derive(Debug,Clone,PartialEq,Eq)]
pub struct PfsSuperblock {
 pub version:u64,pub id:[u32;2],pub fmode:u8,pub clean:u8,pub read_only:u8,pub mode:u16,
 pub block_size:u32,pub backup_count:u32,pub block_count:u64,pub inode_count:u64,
 pub image_block_count:u64,pub inode_block_count:u64,pub superroot_inode:u64
}
impl PfsSuperblock {
 pub fn parse(bytes:&[u8])->Result<Self,PfsError>{
  if bytes.len()<PFS_HEADER_SIZE{return Err(PfsError::TruncatedHeader)}
  let u16at=|o:usize|u16::from_le_bytes(bytes[o..o+2].try_into().unwrap());
  let u32at=|o:usize|u32::from_le_bytes(bytes[o..o+4].try_into().unwrap());
  let u64at=|o:usize|u64::from_le_bytes(bytes[o..o+8].try_into().unwrap());
  let version=u64at(0);if !(1..=2).contains(&version){return Err(PfsError::InvalidVersion)}
  if u64at(8)!=PFS_MAGIC{return Err(PfsError::InvalidMagic)}
  let block_size=u32at(0x20);
  if block_size<4096||block_size>32*1024*1024||!block_size.is_power_of_two(){return Err(PfsError::InvalidBlockSize)}
  let block_count=u64at(0x28); // nblock / backup count, not the image's total block count.
  let inode_count=u64at(0x30);
  let image_block_count=u64at(0x38); // ndblock: total blocks in the image, including header and inode table.
  let inode_block_count=u64at(0x40);
  let superroot_inode=u64at(0x48);
  let inodes_per_block=(block_size as u64)/(PFS_INODE32_SIZE as u64);
  let required_inode_blocks=inode_count.checked_add(inodes_per_block.saturating_sub(1)).ok_or(PfsError::InvalidGeometry)?/inodes_per_block;
  let inode_table_end=1u64.checked_add(inode_block_count).ok_or(PfsError::InvalidGeometry)?;
  if block_count==0||inode_count==0||inode_count>u32::MAX as u64+1||
     image_block_count==0||inode_block_count==0||superroot_inode>=inode_count||
     inodes_per_block==0||required_inode_blocks>inode_block_count||
     image_block_count<=inode_table_end||
     image_block_count.checked_mul(block_size as u64).is_none() {
   return Err(PfsError::InvalidGeometry)
  }
  Ok(Self{version,id:[u32at(0x10),u32at(0x14)],fmode:bytes[0x18],clean:bytes[0x19],read_only:bytes[0x1a],mode:u16at(0x1c),block_size,backup_count:u32at(0x24),block_count,inode_count,image_block_count,inode_block_count,superroot_inode})
 }
 pub fn is_signed(&self)->bool{self.mode&MODE_SIGNED!=0}
 pub fn has_64bit_inodes(&self)->bool{self.mode&MODE_INODE64!=0}
 pub fn is_encrypted(&self)->bool{self.mode&MODE_ENCRYPTED!=0}
 pub fn is_case_insensitive(&self)->bool{self.mode&MODE_CASE_INSENSITIVE!=0}
 pub fn plan_add(&self,_size:u64)->Result<(),PfsError>{
  Err(PfsError::UnsupportedEdit("PFS inode allocation, directory entries, indirect blocks and integrity metadata are not implemented"))
 }
 pub fn plan_delete(&self,_inode:u64)->Result<(),PfsError>{
  Err(PfsError::UnsupportedEdit("Native PFS delete planning is disabled; Android only compacts simple regular-file directory records without reclaiming inode/data blocks"))
 }
}
#[cfg(test)]mod tests{
 use super::*;
 fn fixture()->Vec<u8>{let mut b=vec![0u8;PFS_HEADER_SIZE];b[0..8].copy_from_slice(&1u64.to_le_bytes());b[8..16].copy_from_slice(&PFS_MAGIC.to_le_bytes());b[0x1c..0x1e].copy_from_slice(&8u16.to_le_bytes());b[0x20..0x24].copy_from_slice(&65536u32.to_le_bytes());b[0x28..0x30].copy_from_slice(&1u64.to_le_bytes());b[0x30..0x38].copy_from_slice(&10u64.to_le_bytes());b[0x38..0x40].copy_from_slice(&80u64.to_le_bytes());b[0x40..0x48].copy_from_slice(&2u64.to_le_bytes());b[0x48..0x50].copy_from_slice(&0u64.to_le_bytes());b}
 #[test]fn parses_pfs_header(){let p=PfsSuperblock::parse(&fixture()).unwrap();assert_eq!(p.block_size,65536);assert_eq!(p.image_block_count,80);assert!(p.is_case_insensitive());assert!(!p.is_encrypted());}
 #[test]fn rejects_non_power_of_two_pfs_block_size(){let mut b=fixture();b[0x20..0x24].copy_from_slice(&12288u32.to_le_bytes());assert_eq!(PfsSuperblock::parse(&b),Err(PfsError::InvalidBlockSize));}
 #[test]fn rejects_image_that_ends_inside_inode_table(){let mut b=fixture();b[0x38..0x40].copy_from_slice(&2u64.to_le_bytes());assert_eq!(PfsSuperblock::parse(&b),Err(PfsError::InvalidGeometry));}
 #[test]fn rejects_bad_magic(){let mut b=fixture();b[8]=0;assert_eq!(PfsSuperblock::parse(&b),Err(PfsError::InvalidMagic));}
 #[test]fn exposes_read_only_flag_without_changing_case_mode(){let mut b=fixture();b[0x1a]=1;let p=PfsSuperblock::parse(&b).unwrap();assert_eq!(p.read_only,1);assert!(p.is_case_insensitive());}
 #[test]fn refuses_unimplemented_structural_edits(){let p=PfsSuperblock::parse(&fixture()).unwrap();assert!(p.plan_add(10).is_err());assert!(p.plan_delete(1).is_err());}
}


pub const PFS_INODE32_SIZE: usize = 0xA8;
pub const PFS_DIRECT_BLOCKS: usize = 12;
pub const PFS_INDIRECT_BLOCKS: usize = 5;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PfsInode32 {
    pub mode: u16,
    pub link_count: u16,
    pub flags: u32,
    pub size: u64,
    pub compressed_size: u64,
    pub block_count: u32,
    pub direct_blocks: [u32; PFS_DIRECT_BLOCKS],
    pub indirect_blocks: [u32; PFS_INDIRECT_BLOCKS],
}
impl PfsInode32 {
    pub fn parse(bytes: &[u8]) -> Result<Self, PfsError> {
        if bytes.len() < PFS_INODE32_SIZE { return Err(PfsError::TruncatedHeader); }
        let u16at = |o:usize| u16::from_le_bytes(bytes[o..o+2].try_into().unwrap());
        let u32at = |o:usize| u32::from_le_bytes(bytes[o..o+4].try_into().unwrap());
        let u64at = |o:usize| u64::from_le_bytes(bytes[o..o+8].try_into().unwrap());
        let mut direct_blocks=[0u32;PFS_DIRECT_BLOCKS];
        let mut indirect_blocks=[0u32;PFS_INDIRECT_BLOCKS];
        for (i,v) in direct_blocks.iter_mut().enumerate(){*v=u32at(0x64+i*4);}
        for (i,v) in indirect_blocks.iter_mut().enumerate(){*v=u32at(0x94+i*4);}
        Ok(Self{mode:u16at(0),link_count:u16at(2),flags:u32at(4),size:u64at(8),
            compressed_size:u64at(0x10),block_count:u32at(0x60),direct_blocks,indirect_blocks})
    }
    pub fn parse_for_superblock(sb: &PfsSuperblock, bytes: &[u8]) -> Result<Self, PfsError> {
        if sb.has_64bit_inodes() || sb.is_signed() || sb.is_encrypted() { return Err(PfsError::UnsupportedInodeMode); }
        Self::parse(bytes)
    }
    pub fn is_directory(&self)->bool{self.mode&0x4000!=0}
    pub fn is_file(&self)->bool{self.mode&0x8000!=0}
    pub fn is_compressed(&self)->bool{self.flags&1!=0}
}

#[derive(Debug,Clone,PartialEq,Eq)]
pub struct PfsDirent { pub inode:u32,pub kind:u32,pub name:String,pub record_size:u32 }
#[derive(Debug,Clone,PartialEq,Eq)]
pub enum PfsDirectoryError { Truncated,InvalidRecordSize,InvalidName,InodeOutOfRange(u32),UnsupportedType(u32) }
impl fmt::Display for PfsDirectoryError {
    fn fmt(&self,f:&mut fmt::Formatter<'_>)->fmt::Result{match self{
        Self::Truncated=>write!(f,"PFS directory entry truncated"),Self::InvalidRecordSize=>write!(f,"Invalid PFS directory record size"),
        Self::InvalidName=>write!(f,"Invalid PFS directory name"),Self::InodeOutOfRange(i)=>write!(f,"PFS inode index out of range: {i}"),
        Self::UnsupportedType(t)=>write!(f,"Unsupported PFS directory entry type: {t}")
    }}
}
impl PfsDirent {
    pub fn parse_all(bytes:&[u8],inode_count:u64)->Result<Vec<Self>,PfsDirectoryError>{
        let mut result=Vec::new();let mut offset=0usize;
        while offset<bytes.len(){
            if bytes[offset..].iter().all(|byte| *byte == 0) { break; }
            if bytes.len()-offset<16{return Err(PfsDirectoryError::Truncated)}
            let u32at=|o:usize|u32::from_le_bytes(bytes[o..o+4].try_into().unwrap());
            let inode=u32at(offset);let kind=u32at(offset+4);let name_len=u32at(offset+8) as usize;let record_size=u32at(offset+12);
            if name_len == 0 { return Err(PfsDirectoryError::InvalidName); }
            let min_size=16usize.checked_add(name_len).and_then(|v|v.checked_add(1)).ok_or(PfsDirectoryError::InvalidRecordSize)?;
            if (record_size as usize)<min_size||record_size%8!=0||record_size as usize>bytes.len()-offset{return Err(PfsDirectoryError::InvalidRecordSize)}
            if inode as u64>=inode_count{return Err(PfsDirectoryError::InodeOutOfRange(inode))}
            if !matches!(kind,2|3|4|5){return Err(PfsDirectoryError::UnsupportedType(kind))}
            let name_bytes=&bytes[offset+16..offset+16+name_len];
            if bytes[offset+16+name_len]!=0||name_bytes.contains(&0){return Err(PfsDirectoryError::InvalidName)}
            let name=std::str::from_utf8(name_bytes).map_err(|_|PfsDirectoryError::InvalidName)?.to_string();
            result.push(Self{inode,kind,name,record_size});offset+=record_size as usize;
        }
        Ok(result)
    }
}

#[cfg(test)]
mod inode_dirent_tests {
    use super::*;
    #[test]
    fn parses_pfs_inode32_direct_pointers() {
        let mut bytes=vec![0u8;PFS_INODE32_SIZE];
        bytes[0..2].copy_from_slice(&0x8000u16.to_le_bytes());
        bytes[8..16].copy_from_slice(&4096u64.to_le_bytes());
        bytes[0x60..0x64].copy_from_slice(&1u32.to_le_bytes());
        bytes[0x64..0x68].copy_from_slice(&7u32.to_le_bytes());
        let inode=PfsInode32::parse(&bytes).unwrap();
        assert!(inode.is_file());assert_eq!(inode.size,4096);assert_eq!(inode.direct_blocks[0],7);
    }
    #[test]
    fn parses_inode_read_only_flag_bit_four() {
        let mut bytes=vec![0u8;PFS_INODE32_SIZE];
        bytes[0..2].copy_from_slice(&0x8000u16.to_le_bytes());
        bytes[4..8].copy_from_slice(&(1u32<<4).to_le_bytes());
        let inode=PfsInode32::parse(&bytes).unwrap();
        assert_eq!(inode.flags & (1u32<<4),1u32<<4);
    }

    #[test]
    fn parses_directory_entry() {
        let mut bytes=vec![0u8;24];
        bytes[0..4].copy_from_slice(&1u32.to_le_bytes());
        bytes[4..8].copy_from_slice(&2u32.to_le_bytes());
        bytes[8..12].copy_from_slice(&3u32.to_le_bytes());
        bytes[12..16].copy_from_slice(&24u32.to_le_bytes());
        bytes[16..19].copy_from_slice(b"abc");
        let entries=PfsDirent::parse_all(&bytes,10).unwrap();
        assert_eq!(entries[0].name,"abc");assert_eq!(entries[0].inode,1);
    }
    #[test]
    fn ignores_zero_padding_after_directory_entries() {
        let mut bytes=vec![0u8;4096];
        bytes[0..4].copy_from_slice(&1u32.to_le_bytes());
        bytes[4..8].copy_from_slice(&2u32.to_le_bytes());
        bytes[8..12].copy_from_slice(&3u32.to_le_bytes());
        bytes[12..16].copy_from_slice(&24u32.to_le_bytes());
        bytes[16..19].copy_from_slice(b"abc");
        let entries=PfsDirent::parse_all(&bytes,10).unwrap();
        assert_eq!(entries.len(),1);
        assert_eq!(entries[0].name,"abc");
    }

    #[test]
    fn rejects_pfs_dirent_name_length_larger_than_record() {
        let mut bytes=vec![0u8;24];
        bytes[0..4].copy_from_slice(&1u32.to_le_bytes());
        bytes[4..8].copy_from_slice(&2u32.to_le_bytes());
        bytes[8..12].copy_from_slice(&u32::MAX.to_le_bytes());
        bytes[12..16].copy_from_slice(&24u32.to_le_bytes());
        assert_eq!(PfsDirent::parse_all(&bytes,10),Err(PfsDirectoryError::InvalidRecordSize));
    }

    #[test]
    fn rejects_empty_pfs_dirent_name() {
        let mut bytes=vec![0u8;24];
        bytes[0..4].copy_from_slice(&1u32.to_le_bytes());
        bytes[4..8].copy_from_slice(&2u32.to_le_bytes());
        bytes[8..12].copy_from_slice(&0u32.to_le_bytes());
        bytes[12..16].copy_from_slice(&24u32.to_le_bytes());
        assert_eq!(PfsDirent::parse_all(&bytes,10),Err(PfsDirectoryError::InvalidName));
    }
}
