//! PFS superblock validation for .ffpfs images.
//! This is an independent format reader. File mutation stays gated until inode,
//! dirent, indirect-block and optional signature/hash updates are fully implemented.

use std::fmt;
pub const PFS_MAGIC: u64 = 20_130_315;
pub const PFS_HEADER_SIZE: usize = 0x50;
pub const MODE_SIGNED: u16 = 1 << 0;
pub const MODE_INODE64: u16 = 1 << 1;
pub const MODE_ENCRYPTED: u16 = 1 << 2;
pub const MODE_CASE_INSENSITIVE: u16 = 1 << 3;

#[derive(Debug,Clone,PartialEq,Eq)]
pub enum PfsError { TruncatedHeader,InvalidMagic,InvalidVersion,InvalidBlockSize,InvalidGeometry,UnsupportedEdit(&'static str) }
impl fmt::Display for PfsError {
 fn fmt(&self,f:&mut fmt::Formatter<'_>)->fmt::Result { match self {
 Self::TruncatedHeader=>write!(f,"PFS header truncated"),Self::InvalidMagic=>write!(f,"PFS magic mismatch"),
 Self::InvalidVersion=>write!(f,"Unsupported PFS version"),Self::InvalidBlockSize=>write!(f,"Invalid PFS block size"),
 Self::InvalidGeometry=>write!(f,"Invalid PFS geometry"),Self::UnsupportedEdit(s)=>write!(f,"PFS edit refused: {s}")
 }}
}
#[derive(Debug,Clone,PartialEq,Eq)]
pub struct PfsSuperblock {
 pub version:u64,pub id:[u32;2],pub fmode:u8,pub clean:u8,pub read_only:u8,pub mode:u16,
 pub block_size:u32,pub backup_count:u32,pub block_count:u64,pub inode_count:u64,
 pub data_block_count:u64,pub inode_block_count:u64,pub superroot_inode:u64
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
  let block_count=u64at(0x28);let inode_count=u64at(0x30);let data_block_count=u64at(0x38);
  let inode_block_count=u64at(0x40);let superroot_inode=u64at(0x48);
  if block_count==0||inode_count==0||inode_block_count==0||superroot_inode>=inode_count||
    inode_block_count>block_count||data_block_count>block_count{return Err(PfsError::InvalidGeometry)}
  Ok(Self{version,id:[u32at(0x10),u32at(0x14)],fmode:bytes[0x18],clean:bytes[0x19],read_only:bytes[0x1a],mode:u16at(0x1c),block_size,backup_count:u32at(0x24),block_count,inode_count,data_block_count,inode_block_count,superroot_inode})
 }
 pub fn is_signed(&self)->bool{self.mode&MODE_SIGNED!=0}
 pub fn has_64bit_inodes(&self)->bool{self.mode&MODE_INODE64!=0}
 pub fn is_encrypted(&self)->bool{self.mode&MODE_ENCRYPTED!=0}
 pub fn is_case_insensitive(&self)->bool{self.mode&MODE_CASE_INSENSITIVE!=0}
 pub fn plan_add(&self,_size:u64)->Result<(),PfsError>{
  Err(PfsError::UnsupportedEdit("PFS inode allocation, directory entries, indirect blocks and integrity metadata are not implemented"))
 }
 pub fn plan_delete(&self,_inode:u64)->Result<(),PfsError>{
  Err(PfsError::UnsupportedEdit("PFS inode allocation, directory entries, indirect blocks and integrity metadata are not implemented"))
 }
}
#[cfg(test)]mod tests{
 use super::*;
 fn fixture()->Vec<u8>{let mut b=vec![0u8;PFS_HEADER_SIZE];b[0..8].copy_from_slice(&1u64.to_le_bytes());b[8..16].copy_from_slice(&PFS_MAGIC.to_le_bytes());b[0x1c..0x1e].copy_from_slice(&8u16.to_le_bytes());b[0x20..0x24].copy_from_slice(&65536u32.to_le_bytes());b[0x28..0x30].copy_from_slice(&100u64.to_le_bytes());b[0x30..0x38].copy_from_slice(&10u64.to_le_bytes());b[0x38..0x40].copy_from_slice(&80u64.to_le_bytes());b[0x40..0x48].copy_from_slice(&2u64.to_le_bytes());b[0x48..0x50].copy_from_slice(&0u64.to_le_bytes());b}
 #[test]fn parses_pfs_header(){let p=PfsSuperblock::parse(&fixture()).unwrap();assert_eq!(p.block_size,65536);assert!(p.is_case_insensitive());assert!(!p.is_encrypted());}
 #[test]fn rejects_bad_magic(){let mut b=fixture();b[8]=0;assert_eq!(PfsSuperblock::parse(&b),Err(PfsError::InvalidMagic));}
 #[test]fn refuses_unimplemented_structural_edits(){let p=PfsSuperblock::parse(&fixture()).unwrap();assert!(p.plan_add(10).is_err());assert!(p.plan_delete(1).is_err());}
}
