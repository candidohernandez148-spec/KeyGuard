use aes_gcm::{aead::{Aead, AeadCore, OsRng, Payload}, Aes256Gcm, KeyInit, Nonce};
use jni::{JNIEnv, objects::{JByteArray, JObject}, sys::{jboolean,jbyteArray}};

const LIMIT:usize = 16*1024*1024;
fn packed(data:&[u8])->bool {
    data.starts_with(&[0xff,0xd8,0xff]) || data.starts_with(b"\x89PNG") ||
    data.starts_with(b"PK\x03\x04") || data.starts_with(b"\x1f\x8b") ||
    data.get(4..8)==Some(b"ftyp") || data.get(8..12)==Some(b"WEBP")
}
fn process(key:&[u8], data:&[u8], context:&[u8], decode:bool)->Option<Vec<u8>> {
    let cipher=Aes256Gcm::new_from_slice(key).ok()?;
    if decode {
        if data.len()<29 || data.len()>LIMIT+29 {return None}
        let payload=Payload{msg:&data[12..],aad:context};
        let plain=cipher.decrypt(Nonce::from_slice(&data[..12]),payload).ok()?;
        return match plain.split_first()? {
            (0,bytes)=>Some(bytes.to_vec()),
            (1,bytes)=>zstd::bulk::decompress(bytes,LIMIT).ok(),
            _=>None
        }
    }
    if data.len()>LIMIT {return None}
    let compressed=if packed(data) || data.len()<128 {Vec::new()} else {zstd::bulk::compress(data,2).ok()?};
    let smaller=!compressed.is_empty() && compressed.len()<data.len();
    let mut bytes=vec![smaller as u8];
    bytes.extend_from_slice(if smaller {&compressed} else {data});
    let nonce=Aes256Gcm::generate_nonce(&mut OsRng);
    let mut result=nonce.to_vec();
    result.extend(cipher.encrypt(&nonce,Payload{msg:&bytes,aad:context}).ok()?);
    Some(result)
}

#[no_mangle]
pub extern "system" fn Java_mx_nexa_Engine_transform(mut env:JNIEnv,_obj:JObject,
    key:JByteArray,data:JByteArray,aad:JByteArray,decode:jboolean)->jbyteArray {
    let run=|| {
        let k=env.convert_byte_array(key).ok()?;
        let input=env.convert_byte_array(data).ok()?;
        let context=env.convert_byte_array(aad).ok()?;
        let bytes=process(&k,&input,&context,decode!=0)?;
        Some(env.byte_array_from_slice(&bytes).ok()?.into_raw())
    };
    run().unwrap_or_else(||{
        let _=env.throw_new("java/lang/SecurityException","Clave incorrecta o datos dañados");
        std::ptr::null_mut()
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn authenticated_roundtrip(){
        for bytes in [vec![],vec![3;8192],(0..255).collect()] {
            let enc=process(&[1;32],&bytes,b"part/1",false).unwrap();
            assert_eq!(process(&[1;32],&enc,b"part/1",true).unwrap(),bytes);
            assert!(process(&[1;32],&enc,b"part/2",true).is_none());
            assert!(process(&[2;32],&enc,b"part/1",true).is_none());
            let mut corrupt=enc;corrupt[12]^=1;
            assert!(process(&[1;32],&corrupt,b"part/1",true).is_none());
        }
    }
}

fn grayscale(pixel:i32)->i32 {
    let luminance=(77*((pixel>>16)&255)+150*((pixel>>8)&255)+29*(pixel&255))>>8;
    let gray=((luminance-30)*255/195).clamp(0,255);
    -16777216 | (gray*65793)
}

#[no_mangle]
pub extern "system" fn Java_mx_nexa_Engine_paper(mut env:JNIEnv,_obj:JObject,pixels:jni::objects::JIntArray) {
    let Ok(len)=env.get_array_length(&pixels) else { return };
    if !(1..=5760000).contains(&len) {
        let _=env.throw_new("java/lang/IllegalArgumentException","Imagen demasiado grande");
        return
    }
    let mut row=[0i32;8192];
    for offset in (0..len).step_by(row.len()) {
        let n=(len-offset).min(row.len() as i32) as usize;
        if env.get_int_array_region(&pixels,offset,&mut row[..n]).is_err() {return}
        for value in &mut row[..n] { *value=grayscale(*value); }
        if env.set_int_array_region(&pixels,offset,&row[..n]).is_err() {return}
    }
}
#[test]
fn paper_range() {
    assert_eq!(grayscale(0),-16777216);
    assert_eq!(grayscale(-1),-1);
    assert!((0..255).all(|i|grayscale(i*65793)<=grayscale((i+1)*65793)));
}

#[test]
fn compressed_formats_remain_authenticated() {
    for header in [b"PK\x03\x04".as_slice(),b"\x89PNG",b"0000ftyp",b"RIFF0000WEBP"] {
        let mut bytes=header.to_vec();
        bytes.resize(2048,0);
        assert!(packed(&bytes));
        let encoded=process(&[2;32],&bytes,b"context",false).unwrap();
        assert_eq!(encoded.len(),bytes.len()+29);
        assert_eq!(process(&[2;32],&encoded,b"context",true).unwrap(),bytes);
    }
}
