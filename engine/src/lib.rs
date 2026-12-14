// Compare a trace of crossed keys to words; repeated letters need only one touch.
fn path(word: &str) -> Vec<char> {
    let mut keys: Vec<_> = word.chars().map(|c| match c {
        'á'=>'a','é'=>'e','í'=>'i','ó'=>'o','ú'|'ü'=>'u', _=>c
    }).collect();
    keys.dedup();
    keys
}

fn best(trace: &str, words: &str) -> i32 {
    let t = path(trace);
    if !(3..=64).contains(&t.len()) {return -1;}
    let mut result = -1;
    let mut lowest = usize::MAX;
    for (i, word) in words.lines().enumerate() {
        let w = path(word);
        if w.len()<3 || w.first()!=t.first() || w.last()!=t.last() {continue;}
        let mut row: Vec<usize> = (0..=t.len()).collect();
        for (j, c) in w.iter().enumerate() {
            let mut diagonal = row[0];
            row[0] = 2*(j+1);
            for (k, key) in t.iter().enumerate() {
                let previous = row[k+1];
                row[k+1] = (diagonal + if key==c {0} else {2}).min(row[k]+1).min(previous+2);
                diagonal = previous;
            }
        }
        let score = row[t.len()];
        if score < lowest && score <= t.len()/2 {
            lowest = score;
            result = i as i32;
        }
    }
    result
}

#[cfg(target_os="android")]
#[no_mangle]
pub extern "system" fn Java_mx_keyguard_Trace_matchWord(
    mut env: jni::JNIEnv, _obj: jni::objects::JObject,
    trace: jni::objects::JString, words: jni::objects::JString
) -> i32 {
    let Ok(t) = env.get_string(&trace) else {return -1};
    let input: String = t.into();
    let Ok(w) = env.get_string(&words) else {return -1};
    let dictionary: String = w.into();
    best(&input, &dictionary)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn gestures() {
        let words = "hola\nmañana\nMéxico\nperro\nadiós";
        assert_eq!(best("hojla", words),0);
        assert_eq!(best("mañana",words),1);
        assert_eq!(best("pero",words),3);
        assert_eq!(best("adios",words),4);
        assert_eq!(best("xyz",words),-1);
        assert_eq!(best("ho",words),-1);
    }
}
