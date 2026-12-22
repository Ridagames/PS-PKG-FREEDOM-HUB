//! exFAT volume geometry, file-cluster mapping and allocation-bitmap primitives.
//! This Rust module exposes validated bitmap primitives, not a general-purpose allocator.
//! Android's direct editor marks both boot regions dirty, commits directory/FAT/bitmap
//! changes through verified SAF transactions, refreshes PercentInUse and clears the backup
//! dirty flag before the main one. File creation and directory-slot growth remain disabled.
use std::fmt;
use std::collections::HashSet;
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum VolumeError { TruncatedBootSector, InvalidSignature, InvalidGeometry, ClusterOutOfRange(u32), CorruptFatChain(u32), FatTableTooShort, FileRangeOutOfBounds, InvalidAllocationBitmap, NoFreeClusters, ArithmeticOverflow }
impl fmt::Display for VolumeError {
 fn fmt(&self,f:&mut fmt::Formatter<'_>)->fmt::Result { match self {
 Self::TruncatedBootSector=>write!(f,"exFAT boot sector truncated"), Self::InvalidSignature=>write!(f,"Invalid exFAT boot signature"),
 Self::InvalidGeometry=>write!(f,"Invalid exFAT volume geometry"), Self::ClusterOutOfRange(c)=>write!(f,"exFAT cluster out of range: {c}"),
 Self::CorruptFatChain(c)=>write!(f,"Corrupt exFAT FAT chain at cluster {c}"), Self::FatTableTooShort=>write!(f,"exFAT FAT table is truncated"),
 Self::FileRangeOutOfBounds=>write!(f,"File range exceeds allocated data length"), Self::InvalidAllocationBitmap=>write!(f,"exFAT allocation bitmap is truncated"), Self::NoFreeClusters=>write!(f,"No contiguous free exFAT cluster run available"), Self::ArithmeticOverflow=>write!(f,"exFAT offset arithmetic overflow")
 }}
}
#[derive(Debug,Clone,PartialEq,Eq)]
pub struct ExfatVolume {
 pub partition_offset:u64,pub volume_length_sectors:u64,pub fat_offset_sectors:u32,pub fat_length_sectors:u32,
 pub cluster_heap_offset_sectors:u32,pub cluster_count:u32,pub root_cluster:u32,pub sector_size:u32,
 pub sectors_per_cluster:u32,pub cluster_size:u64
}
#[derive(Debug,Clone,PartialEq,Eq)]
pub struct PhysicalSegment { pub source_offset:u64,pub length:u64,pub logical_offset:u64 }
impl ExfatVolume {
 pub fn parse_boot_sector(boot:&[u8],partition_offset:u64)->Result<Self,VolumeError>{
  if boot.len()<512{return Err(VolumeError::TruncatedBootSector)}
  if &boot[3..11]!=b"EXFAT   "||boot[510]!=0x55||boot[511]!=0xAA{return Err(VolumeError::InvalidSignature)}
  let volume_length_sectors=u64::from_le_bytes(boot[72..80].try_into().unwrap());
  let fat_offset_sectors=u32::from_le_bytes(boot[80..84].try_into().unwrap());
  let fat_length_sectors=u32::from_le_bytes(boot[84..88].try_into().unwrap());
  let cluster_heap_offset_sectors=u32::from_le_bytes(boot[88..92].try_into().unwrap());
  let cluster_count=u32::from_le_bytes(boot[92..96].try_into().unwrap());
  let root_cluster=u32::from_le_bytes(boot[96..100].try_into().unwrap());
  let ss=boot[108];let cs=boot[109];if !(9..=12).contains(&ss)||cs>25||boot[110]!=1||!(boot[112]<=100||boot[112]==0xFF){return Err(VolumeError::InvalidGeometry)}
  let sector_size=1u32.checked_shl(ss as u32).ok_or(VolumeError::InvalidGeometry)?;
  let sectors_per_cluster=1u32.checked_shl(cs as u32).ok_or(VolumeError::InvalidGeometry)?;
  let cluster_size=(sector_size as u64).checked_mul(sectors_per_cluster as u64).ok_or(VolumeError::ArithmeticOverflow)?;
  let heap_end=(cluster_heap_offset_sectors as u64).checked_add((cluster_count as u64).checked_mul(sectors_per_cluster as u64).ok_or(VolumeError::ArithmeticOverflow)?).ok_or(VolumeError::ArithmeticOverflow)?;
  let fat_end=(fat_offset_sectors as u64).checked_add(fat_length_sectors as u64).ok_or(VolumeError::ArithmeticOverflow)?;
  if volume_length_sectors==0||cluster_count==0||cluster_count>0xFFFF_FFF5||root_cluster<2||root_cluster>=cluster_count+2||heap_end>volume_length_sectors||fat_end>volume_length_sectors||(cluster_heap_offset_sectors as u64)<fat_end||fat_offset_sectors<24||cluster_size>(32*1024*1024)||(fat_length_sectors as u64*sector_size as u64)<((cluster_count as u64+2)*4){return Err(VolumeError::InvalidGeometry)}
  Ok(Self{partition_offset,volume_length_sectors,fat_offset_sectors,fat_length_sectors,cluster_heap_offset_sectors,cluster_count,root_cluster,sector_size,sectors_per_cluster,cluster_size})
 }
 pub fn cluster_offset(&self,cluster:u32)->Result<u64,VolumeError>{
  if cluster<2||cluster>=self.cluster_count+2{return Err(VolumeError::ClusterOutOfRange(cluster))}
  let sector=(self.cluster_heap_offset_sectors as u64).checked_add((cluster as u64-2).checked_mul(self.sectors_per_cluster as u64).ok_or(VolumeError::ArithmeticOverflow)?).ok_or(VolumeError::ArithmeticOverflow)?;
  self.partition_offset.checked_add(sector.checked_mul(self.sector_size as u64).ok_or(VolumeError::ArithmeticOverflow)?).ok_or(VolumeError::ArithmeticOverflow)
 }
 pub fn file_clusters(&self,first_cluster:u32,data_length:u64,no_fat_chain:bool,fat:&[u8])->Result<Vec<u32>,VolumeError>{
  if data_length==0{return Ok(Vec::new())}
  let count=data_length.checked_add(self.cluster_size-1).ok_or(VolumeError::ArithmeticOverflow)?/self.cluster_size;
  if count>self.cluster_count as u64||count>1_000_000{return Err(VolumeError::InvalidGeometry)}
  if first_cluster<2||first_cluster>=self.cluster_count+2{return Err(VolumeError::ClusterOutOfRange(first_cluster))}
  if no_fat_chain{let last=(first_cluster as u64).checked_add(count-1).ok_or(VolumeError::ArithmeticOverflow)?;if last>=self.cluster_count as u64+2{return Err(VolumeError::ClusterOutOfRange(last as u32))}return Ok((0..count).map(|i|first_cluster+i as u32).collect())}
  let required=(self.cluster_count as usize+2).checked_mul(4).ok_or(VolumeError::ArithmeticOverflow)?;if fat.len()<required{return Err(VolumeError::FatTableTooShort)}
  let mut chain=Vec::with_capacity(count as usize);let mut seen=HashSet::with_capacity(count as usize);let mut current=first_cluster;
  for i in 0..count {
   if current<2 || current>=self.cluster_count+2 || !seen.insert(current) {
    return Err(VolumeError::CorruptFatChain(current));
   }
   chain.push(current);
   let at=(current as usize).checked_mul(4).ok_or(VolumeError::ArithmeticOverflow)?;
   let next=u32::from_le_bytes(fat[at..at+4].try_into().unwrap());
   if i+1==count {
    // A chain that continues beyond DataLength is malformed for this file.
    // Requiring EOC prevents a truncated/corrupt chain from being treated as complete.
    if next<0xFFFF_FFF8 { return Err(VolumeError::CorruptFatChain(next)); }
    break;
   }
   if next>=0xFFFF_FFF8 || next==0xFFFF_FFF7 || next<2 || next>=self.cluster_count+2 {
    return Err(VolumeError::CorruptFatChain(next));
   }
   current=next;
  }
  Ok(chain)
 }
 pub fn map_file_range(&self,clusters:&[u32],data_length:u64,offset:u64,length:u64)->Result<Vec<PhysicalSegment>,VolumeError>{
  if length==0 || offset>data_length || length>data_length-offset {
   return Err(VolumeError::FileRangeOutOfBounds);
  }
  let needed=data_length.checked_add(self.cluster_size-1).ok_or(VolumeError::ArithmeticOverflow)?/self.cluster_size;
  if needed>clusters.len() as u64 { return Err(VolumeError::FileRangeOutOfBounds); }
  let mut seen=HashSet::with_capacity(needed.min(1_000_000) as usize);
  for &cluster in clusters.iter().take(needed as usize) {
   if cluster<2 || cluster>=self.cluster_count+2 || !seen.insert(cluster) {
    return Err(VolumeError::CorruptFatChain(cluster));
   }
  }
  let end=offset.checked_add(length).ok_or(VolumeError::ArithmeticOverflow)?;
  let mut logical=offset;
  let mut out=Vec::new();
  while logical<end {
   let ci=(logical/self.cluster_size) as usize;
   let within=logical%self.cluster_size;
   let cluster=*clusters.get(ci).ok_or(VolumeError::FileRangeOutOfBounds)?;
   let chunk=(self.cluster_size-within).min(end-logical);
   let source_offset=self.cluster_offset(cluster)?.checked_add(within).ok_or(VolumeError::ArithmeticOverflow)?;
   out.push(PhysicalSegment{source_offset,length:chunk,logical_offset:logical});
   logical=logical.checked_add(chunk).ok_or(VolumeError::ArithmeticOverflow)?;
  }
  Ok(out)
 }
}
/// Validated in-memory view of the exFAT allocation bitmap.
/// Bit zero represents cluster 2; a set bit means the cluster is allocated.
#[derive(Debug,Clone,PartialEq,Eq)]
pub struct ExfatAllocationBitmap {
 pub cluster_count:u32,
 pub bytes:Vec<u8>,
}
impl ExfatAllocationBitmap {
 pub fn parse(cluster_count:u32,bytes:&[u8])->Result<Self,VolumeError>{
  if cluster_count==0||cluster_count>0xFFFF_FFF5{return Err(VolumeError::InvalidGeometry)}
  let required_u64=(cluster_count as u64+7)/8;
  let required=usize::try_from(required_u64).map_err(|_|VolumeError::ArithmeticOverflow)?;
  if bytes.len()<required{return Err(VolumeError::InvalidAllocationBitmap)}
  let used_bits=cluster_count%8;
  if used_bits!=0 {
   let valid_mask=(1u8<<used_bits)-1;
   if bytes[required-1]&!valid_mask!=0{return Err(VolumeError::InvalidAllocationBitmap)}
  }
  Ok(Self{cluster_count,bytes:bytes[..required].to_vec()})
 }
 fn bit_index(&self,cluster:u32)->Result<(usize,u8),VolumeError>{
  if cluster<2||cluster>=self.cluster_count+2{return Err(VolumeError::ClusterOutOfRange(cluster))}
  let index=(cluster-2) as usize;
  Ok((index/8,1u8<<(index%8)))
 }
 pub fn is_allocated(&self,cluster:u32)->Result<bool,VolumeError>{
  let (byte,mask)=self.bit_index(cluster)?;
  Ok(self.bytes[byte]&mask!=0)
 }
 pub fn set_allocated(&mut self,cluster:u32,allocated:bool)->Result<(),VolumeError>{
  let (byte,mask)=self.bit_index(cluster)?;
  if allocated{self.bytes[byte]|=mask}else{self.bytes[byte]&=!mask}
  Ok(())
 }
 /// Find a contiguous run of free clusters, preferring the requested cluster hint.
 pub fn find_free_run(&self,count:u32,hint:u32)->Result<u32,VolumeError>{
  if count==0||count>self.cluster_count{return Err(VolumeError::NoFreeClusters)}
  let last=self.cluster_count+2-count;
  let first=hint.clamp(2,last);
  if let Some(start)=self.find_free_run_in_range(first,last+count-1,count)? { return Ok(start); }
  if first>2 {
   if let Some(start)=self.find_free_run_in_range(2,first+count-2,count)? { return Ok(start); }
  }
  Err(VolumeError::NoFreeClusters)
 }
 fn find_free_run_in_range(&self,scan_start:u32,scan_end:u32,count:u32)->Result<Option<u32>,VolumeError>{
  let mut run_start=scan_start;
  let mut run_length=0u32;
  for cluster in scan_start..=scan_end {
   if self.is_allocated(cluster)? {
    run_length=0;
    run_start=cluster.saturating_add(1);
   } else {
    run_length+=1;
    if run_length==count { return Ok(Some(run_start)); }
   }
  }
  Ok(None)
 }
}

#[cfg(test)]mod tests{
 use super::*;
 fn boot()->Vec<u8>{let mut b=vec![0u8;512];b[3..11].copy_from_slice(b"EXFAT   ");b[72..80].copy_from_slice(&10000u64.to_le_bytes());b[80..84].copy_from_slice(&24u32.to_le_bytes());b[84..88].copy_from_slice(&100u32.to_le_bytes());b[88..92].copy_from_slice(&256u32.to_le_bytes());b[92..96].copy_from_slice(&100u32.to_le_bytes());b[96..100].copy_from_slice(&2u32.to_le_bytes());b[108]=9;b[109]=2;b[110]=1;b[112]=0xFF;b[510]=0x55;b[511]=0xAA;b}
 #[test]fn parses_and_updates_exfat_allocation_bitmap(){
  let mut bitmap=ExfatAllocationBitmap::parse(16,&[0b0000_0011,0]).unwrap();
  assert!(bitmap.is_allocated(2).unwrap());
  assert!(bitmap.is_allocated(3).unwrap());
  assert!(!bitmap.is_allocated(4).unwrap());
  bitmap.set_allocated(3,false).unwrap();
  assert!(!bitmap.is_allocated(3).unwrap());
  bitmap.set_allocated(4,true).unwrap();
  assert!(bitmap.is_allocated(4).unwrap());
 }
 #[test]fn finds_contiguous_free_exfat_clusters(){
  let bitmap=ExfatAllocationBitmap::parse(16,&[0b0000_0011,0]).unwrap();
  assert_eq!(bitmap.find_free_run(3,2).unwrap(),4);
 }
 #[test]fn wraps_exfat_free_run_search_to_beginning(){
  let bitmap=ExfatAllocationBitmap::parse(16,&[0b0000_0011,0b0011_0000]).unwrap();
  assert_eq!(bitmap.find_free_run(3,14).unwrap(),4);
 }
 #[test]fn rejects_bitmap_cluster_outside_volume(){
  let bitmap=ExfatAllocationBitmap::parse(16,&[0,0]).unwrap();
  assert_eq!(bitmap.is_allocated(18),Err(VolumeError::ClusterOutOfRange(18)));
 }
 #[test]fn rejects_truncated_exfat_allocation_bitmap(){
  assert_eq!(ExfatAllocationBitmap::parse(16,&[0]),Err(VolumeError::InvalidAllocationBitmap));
 }
 #[test]fn rejects_nonzero_unused_exfat_bitmap_tail_bits(){
  assert_eq!(ExfatAllocationBitmap::parse(9,&[0,0b1111_1110]),Err(VolumeError::InvalidAllocationBitmap));
 }
 #[test]fn rejects_impossible_exfat_bitmap_cluster_count(){
  assert_eq!(ExfatAllocationBitmap::parse(u32::MAX,&[]),Err(VolumeError::InvalidGeometry));
 }
 #[test]fn parses_geometry_and_maps_contiguous_file(){let v=ExfatVolume::parse_boot_sector(&boot(),0).unwrap();assert_eq!(v.cluster_size,2048);let c=v.file_clusters(2,3000,true,&[]).unwrap();assert_eq!(c,vec![2,3]);let r=v.map_file_range(&c,3000,1900,300).unwrap();assert_eq!(r.len(),2);assert_eq!(r[0].length,148);assert_eq!(r[1].length,152);}
 #[test]fn resolves_fat_chain(){let v=ExfatVolume::parse_boot_sector(&boot(),0).unwrap();let mut fat=vec![0u8;(v.cluster_count as usize+2)*4];fat[8..12].copy_from_slice(&9u32.to_le_bytes());fat[36..40].copy_from_slice(&0xFFFF_FFFFu32.to_le_bytes());assert_eq!(v.file_clusters(2,3000,false,&fat).unwrap(),vec![2,9]);}
 #[test]fn rejects_bad_geometry(){let mut b=boot();b[92..96].copy_from_slice(&0u32.to_le_bytes());assert_eq!(ExfatVolume::parse_boot_sector(&b,0),Err(VolumeError::InvalidGeometry));}
 #[test]fn rejects_texfat_two_fat_volume(){let mut b=boot();b[110]=2;assert_eq!(ExfatVolume::parse_boot_sector(&b,0),Err(VolumeError::InvalidGeometry));}
 #[test]fn rejects_invalid_percent_in_use(){let mut b=boot();b[112]=101;assert_eq!(ExfatVolume::parse_boot_sector(&b,0),Err(VolumeError::InvalidGeometry));}
 #[test]fn rejects_fat_inside_reserved_boot_regions(){let mut b=boot();b[80..84].copy_from_slice(&12u32.to_le_bytes());assert_eq!(ExfatVolume::parse_boot_sector(&b,0),Err(VolumeError::InvalidGeometry));}
 #[test]fn rejects_cluster_size_above_exfat_limit(){let mut b=boot();b[109]=17;assert_eq!(ExfatVolume::parse_boot_sector(&b,0),Err(VolumeError::InvalidGeometry));}
 #[test]fn rejects_fat_cluster_heap_overlap(){let mut b=boot();b[88..92].copy_from_slice(&100u32.to_le_bytes());assert_eq!(ExfatVolume::parse_boot_sector(&b,0),Err(VolumeError::InvalidGeometry));}
 #[test]fn rejects_cyclic_fat_chain(){let v=ExfatVolume::parse_boot_sector(&boot(),0).unwrap();let mut fat=vec![0u8;(v.cluster_count as usize+2)*4];fat[8..12].copy_from_slice(&9u32.to_le_bytes());fat[36..40].copy_from_slice(&2u32.to_le_bytes());assert_eq!(v.file_clusters(2,5000,false,&fat),Err(VolumeError::CorruptFatChain(2)));}
 #[test]fn rejects_short_fat_table(){let v=ExfatVolume::parse_boot_sector(&boot(),0).unwrap();assert_eq!(v.file_clusters(2,3000,false,&[0u8;16]),Err(VolumeError::FatTableTooShort));}
 #[test]fn detects_partition_offset_overflow(){let v=ExfatVolume::parse_boot_sector(&boot(),u64::MAX).unwrap();assert_eq!(v.cluster_offset(2),Err(VolumeError::ArithmeticOverflow));}
 #[test]fn rejects_fat_chain_that_continues_past_file_length(){let v=ExfatVolume::parse_boot_sector(&boot(),0).unwrap();let mut fat=vec![0u8;(v.cluster_count as usize+2)*4];fat[8..12].copy_from_slice(&9u32.to_le_bytes());fat[36..40].copy_from_slice(&10u32.to_le_bytes());assert_eq!(v.file_clusters(2,3000,false,&fat),Err(VolumeError::CorruptFatChain(10)));}
 #[test]fn rejects_invalid_cluster_map_before_range_mapping(){let v=ExfatVolume::parse_boot_sector(&boot(),0).unwrap();assert_eq!(v.map_file_range(&[2,2],3000,0,100),Err(VolumeError::CorruptFatChain(2)));}
 #[test]fn rejects_short_cluster_map_before_range_mapping(){let v=ExfatVolume::parse_boot_sector(&boot(),0).unwrap();assert_eq!(v.map_file_range(&[2],3000,0,100),Err(VolumeError::FileRangeOutOfBounds));}
 #[test]fn rejects_file_range_past_eof(){let v=ExfatVolume::parse_boot_sector(&boot(),0).unwrap();assert_eq!(v.map_file_range(&[2],100,90,11),Err(VolumeError::FileRangeOutOfBounds));}
}
