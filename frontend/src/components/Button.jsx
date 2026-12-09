// 재사용 가능한 버튼 컴포넌트
// type: 'button'(기본값) 또는 'submit'(form 제출용)
// disabled: true이면 버튼을 누를 수 없음.
function Button({ label, onClick, type = 'button', disabled = false }) {
  return (
    <button
      type={type}
      onClick={onClick}
      disabled={disabled}
      style={{ 
        padding: '8px 16px',
        fontSize: '16px',
        cursor: disabled ? 'not-allowed': 'pointer',
       }}
    >
      {label}
    </button>
  )
}

export default Button
