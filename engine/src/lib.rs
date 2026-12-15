use aes_gcm::{aead::{Aead, AeadCore, OsRng, Payload}, Aes256Gcm, KeyInit, Nonce};
use jni::{JNIEnv, objects::{JByteArray, JObject}, sys::{jboolean,jbyteArray}};

const LIMIT:usize = 16*1024*1024;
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
    let compressed=zstd::bulk::compress(data,2).ok()?;
    let smaller=compressed.len()<data.len();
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
