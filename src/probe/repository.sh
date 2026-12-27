# Makes the throwaway repositories for the probe in the folder $1: server.git, a clone "work" on main with an uncommitted edit, and "other", somebody else's clone.
set -e
cd "$1"
git init -q --bare -b main server.git
git init -q -b main work
cd work
git config user.name "Probe"; git config user.email probe@example.com; git config core.autocrlf false; git config commit.gpgsign false; git config core.hooksPath none
git remote add origin ../server.git
mkdir Assets
printf 'a\nb\nc\n' > Assets/Oyuncu.cs
printf 'x: base\n' > Assets/Main.unity
printf 'other\n' > other.cs
printf 'base\n' > one.cs
printf 'base\n' > two.cs
printf '\000base' > logo.png
printf '.idea/\n' > .gitignore
printf 'Microsoft Visual Studio Solution File, Format Version 12.00\nGlobal\nEndGlobal\n' > probe.sln
git add -A; git commit -qm base
git branch behind
branch() { git switch -q -c "$1" base; }
git tag base
branch feature; printf 'a\nfeature\nc\n' > Assets/Oyuncu.cs; printf 'x: feature\n' > Assets/Main.unity; git commit -qam "on feature"
branch refused; printf 'refused\n' > one.cs; printf 'refused\n' > two.cs; git commit -qam "on refused"
branch cancelled; printf 'cancelled\n' > one.cs; git commit -qam "on cancelled"
branch binary; printf '\000binary' > logo.png; git commit -qam "on binary"
branch clean; echo clean > clean.cs; git add -A; git commit -qm "on clean"
branch ahead; echo ahead > ahead.cs; git add -A; git commit -qm "on ahead"
git switch -q main
printf 'a\nmain\nc\n' > Assets/Oyuncu.cs; printf 'x: main\n' > Assets/Main.unity; printf 'main\n' > one.cs; printf 'main\n' > two.cs; printf '\000main' > logo.png; echo new > new.cs
git add -A; git commit -qm "on main"
git tag -d base > /dev/null
git push -q -u origin --all
git switch -q ahead; git commit -q --allow-empty -m "not pushed"; git switch -q main
git branch -q only-local
# Made from a branch on the server, as "git switch -c other-name origin/feature" does: it follows that one under another name.
git switch -q -c other-name --track origin/feature; git commit -q --allow-empty -m "own work"; git switch -q main
# On the server and as a local branch with a commit of its own, but unknown here as a branch of the server.
git switch -q --no-track -c parted origin/behind; echo parted > parted.cs; git add -A; git commit -qm "on parted"; git push -q origin parted; git commit -q --allow-empty -m "not pushed"; git update-ref -d refs/remotes/origin/parted; git switch -q main
echo "edited, not committed" >> other.cs
cd ..
git clone -q server.git other
cd other
# A branch only the server has.
git switch -q --no-track -c pull origin/behind; printf 'pull\n' > one.cs; git -c user.name=o -c user.email=o@example.com commit -qam "on pull"; git push -q origin pull pull:refs/pull/7/head
# The pull request to look at: two texts, a scene, a binary and a deleted file are in conflict, one file is not.
git switch -q --no-track -c look origin/behind; printf 'a\nlook\nc\n' > Assets/Oyuncu.cs; printf 'x: look\n' > Assets/Main.unity; printf 'look\n' > one.cs; git rm -q two.cs; printf '\000look' > logo.png; echo fine > fine.cs; git add -A; git -c user.name=o -c user.email=o@example.com commit -qm "on look"; git push -q origin look look:refs/pull/8/head
git switch -q refused; printf 'somebody\n' > two.cs; git -c user.name=o -c user.email=o@example.com commit -qam "somebody else"
